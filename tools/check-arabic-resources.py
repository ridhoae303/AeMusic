#!/usr/bin/env python3
"""Verify Arabic resources, formatting placeholders, and RTL opt-in for eXMusic."""
from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
PLACEHOLDER = re.compile(r"%(?:\d+\$)?(?:\.\d+)?[sdif]")
ARABIC_PLURAL_CATEGORIES = {"zero", "one", "two", "few", "many", "other"}


def fail(message: str) -> None:
    print(f"Arabic resource check failed: {message}", file=sys.stderr)
    raise SystemExit(1)


def placeholders(value: str | None) -> list[str]:
    return sorted(PLACEHOLDER.findall(value or ""))


def main() -> None:
    base_path = ROOT / "app/src/main/res/values/strings.xml"
    arabic_path = ROOT / "app/src/main/res/values-ar/strings.xml"
    manifest_path = ROOT / "app/src/main/AndroidManifest.xml"
    app_language_path = ROOT / "app/src/main/kotlin/app/exmusic/exilonium/utils/AppLanguage.kt"
    activity_path = ROOT / "app/src/main/kotlin/app/exmusic/exilonium/MainActivity.kt"
    gradle_path = ROOT / "app/build.gradle.kts"
    wrapper_renderer_path = ROOT / "app/src/main/kotlin/app/exmusic/exilonium/ui/screens/wrapper/WrapperShareRenderer.kt"

    base = ET.parse(base_path).getroot()
    arabic = ET.parse(arabic_path).getroot()
    base_strings = {node.get("name"): node for node in base.findall("string")}
    arabic_strings = {node.get("name"): node for node in arabic.findall("string")}

    missing = sorted(set(base_strings) - set(arabic_strings))
    extra = sorted(set(arabic_strings) - set(base_strings))
    if missing or extra:
        fail(f"missing Arabic strings={missing}; extra Arabic strings={extra}")

    mismatches = []
    for name, base_node in base_strings.items():
        translated_node = arabic_strings[name]
        if placeholders(base_node.text) != placeholders(translated_node.text):
            mismatches.append(name)
        if base_node.get("formatted") != translated_node.get("formatted"):
            fail(f"formatted attribute differs for {name}")
    if mismatches:
        fail(f"format placeholders differ for: {mismatches}")

    base_plurals = {node.get("name"): node for node in base.findall("plurals")}
    arabic_plurals = {node.get("name"): node for node in arabic.findall("plurals")}
    if set(base_plurals) != set(arabic_plurals):
        fail("plural resource names differ from the base locale")
    for name, base_node in base_plurals.items():
        arabic_node = arabic_plurals[name]
        categories = {item.get("quantity") for item in arabic_node.findall("item")}
        if categories != ARABIC_PLURAL_CATEGORIES:
            fail(f"{name} must define {sorted(ARABIC_PLURAL_CATEGORIES)}, got {sorted(categories)}")
        base_args = sorted({arg for item in base_node.findall("item") for arg in placeholders(item.text)})
        arabic_args = sorted({arg for item in arabic_node.findall("item") for arg in placeholders(item.text)})
        if base_args != arabic_args:
            fail(f"format placeholders differ in plural resource {name}")

    manifest = ET.parse(manifest_path).getroot()
    application = manifest.find("application")
    if application is None or application.get(ANDROID_NS + "supportsRtl") != "true":
        fail("AndroidManifest.xml must opt in with android:supportsRtl=true")

    app_language = app_language_path.read_text(encoding="utf-8")
    if not re.search(r'Arabic\("ar",\s*"العربية"\)', app_language):
        fail("Arabic must remain in the in-app language selector")
    activity = activity_path.read_text(encoding="utf-8")
    if "resources.configuration.layoutDirection" not in activity or "LocalLayoutDirection" not in activity:
        fail("Compose root must follow the active Android layout direction")
    if "generateLocaleConfig = true" not in gradle_path.read_text(encoding="utf-8"):
        fail("Android per-app locale configuration generation must stay enabled")
    wrapper_renderer = wrapper_renderer_path.read_text(encoding="utf-8")
    if "StaticLayout.Builder" not in wrapper_renderer or "TextDirectionHeuristics.FIRSTSTRONG_RTL" not in wrapper_renderer:
        fail("Wrapper share-card text must use bidi-aware RTL text layout")

    for name in ("arrow_forward.xml", "chevron_back.xml", "chevron_forward.xml"):
        path = ROOT / "app/src/main/res/drawable" / name
        if 'android:autoMirrored="true"' not in path.read_text(encoding="utf-8"):
            fail(f"{name} must mirror in RTL layouts")

    # Avoid absolute horizontal layout APIs in the Compose UI; Start/End are direction-aware.
    ui_root = ROOT / "app/src/main/kotlin/app/exmusic/exilonium/ui"
    absolute_patterns = re.compile(
        r"(?:Arrangement\.Absolute|TextAlign\.(?:Left|Right)|"
        r"Alignment\.(?:CenterLeft|CenterRight|TopLeft|TopRight|BottomLeft|BottomRight)|"
        r"\.padding\(\s*(?:left|right)\s*=|PaddingValues\([^)]*(?:left|right)\s*=)"
    )
    offenders = []
    for source in ui_root.rglob("*.kt"):
        content = source.read_text(encoding="utf-8")
        if absolute_patterns.search(content):
            offenders.append(str(source.relative_to(ROOT)))
    if offenders:
        fail(f"absolute horizontal layout API found in: {offenders}")

    # Legacy View/XML resources must use start/end so Android can mirror them.
    absolute_xml_attributes = {
        "layout_marginLeft", "layout_marginRight", "paddingLeft", "paddingRight",
        "drawableLeft", "drawableRight", "layout_toLeftOf", "layout_toRightOf",
        "layout_alignParentLeft", "layout_alignParentRight",
    }
    xml_offenders = []
    for resource in (ROOT / "app/src/main/res").rglob("*.xml"):
        try:
            xml_root = ET.parse(resource).getroot()
        except ET.ParseError:
            continue
        for element in xml_root.iter():
            for attribute in element.attrib:
                local_name = attribute.rsplit("}", 1)[-1]
                if local_name in absolute_xml_attributes:
                    xml_offenders.append(
                        f"{resource.relative_to(ROOT)}:{element.tag}:{local_name}"
                    )
    if xml_offenders:
        fail(f"absolute horizontal XML attributes found in: {xml_offenders}")

    # User-visible lyrics labels must come from localized resources.
    lyrics_dialogs = ROOT / "app/src/main/kotlin/app/exmusic/exilonium/ui/screens/player/LyricsDialogs.kt"
    lyrics_source = lyrics_dialogs.read_text(encoding="utf-8")
    for literal in ("Search song or artist", 'text = "Word"', '-> "Earlier"', '-> "Later"', '-> "Default"'):
        if literal in lyrics_source:
            fail(f"hardcoded user-visible lyrics label remains: {literal}")
    required_arabic_keys = {
        "format_seconds_decimal", "lyrics_search_song_or_artist", "lyrics_word_synced_short",
        "lyrics_offset_earlier", "lyrics_offset_later", "lyrics_offset_default",
    }
    missing_ui_keys = sorted(required_arabic_keys - set(arabic_strings))
    if missing_ui_keys:
        fail(f"missing Arabic UI labels: {missing_ui_keys}")

    # Only product/technology names and formatting-only symbols may remain Latin-only.
    latin_exceptions = {
        "format_multiplier", "quote_open", "quote_close", "github",
        "color_source_material_you", "darkness_amoled", "android_auto",
        "sponsor_block", "piped", "stream_source_youtube_music",
        "stream_source_yt_dlp", "spotify",
    }
    non_arabic_labels = []
    arabic_script = re.compile(r"[\u0600-\u06ff]")
    for name, node in arabic_strings.items():
        value = "".join(node.itertext()).strip()
        if value and not arabic_script.search(value) and name not in latin_exceptions:
            non_arabic_labels.append(name)
    if non_arabic_labels:
        fail(f"unexpected untranslated Latin-only labels: {non_arabic_labels}")

    print(
        f"Arabic resource check passed: {len(arabic_strings)} / {len(base_strings)} strings, "
        f"{len(arabic_plurals)} complete plural resources, RTL configuration verified."
    )


if __name__ == "__main__":
    main()
