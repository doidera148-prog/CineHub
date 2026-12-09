#!/usr/bin/env python3
"""Ajusta o AndroidManifest gerado por `cargo tauri android init` para também funcionar no Google TV.

- Declara recursos de TV (leanback) e torna o toque opcional.
- Mantém LAUNCHER para celulares/tablets e adiciona LEANBACK_LAUNCHER para TVs.
- Define o banner exibido no launcher da TV.

Uso: python3 patch_manifest.py caminho/para/AndroidManifest.xml
"""
import pathlib
import re
import sys

FEATURES = (
    "android.software.leanback",
    "android.hardware.touchscreen",
)
LAUNCHER = '<category android:name="android.intent.category.LAUNCHER" />'
LEANBACK = '<category android:name="android.intent.category.LEANBACK_LAUNCHER" />'


def fail(message: str) -> None:
    # Falha explícita: um manifesto sem as alterações de TV não pode passar como "ajustado".
    sys.exit(f"erro ao ajustar o manifesto para TV: {message}")


def ensure_feature(xml: str, feature: str) -> str:
    marker = f'android:name="{feature}"'
    if marker in xml:
        return xml

    element = (
        f'    <uses-feature android:name="{feature}" '
        'android:required="false" />'
    )
    xml, count = re.subn(
        r"(<manifest\b[^>]*>)",
        lambda match: match.group(1) + "\n" + element,
        xml,
        count=1,
    )
    if count == 0:
        fail("tag <manifest> não encontrada")
    return xml


def main(path: str) -> None:
    manifest = pathlib.Path(path)
    xml = manifest.read_text(encoding="utf-8")

    for feature in FEATURES:
        xml = ensure_feature(xml, feature)

    # As duas categorias devem pertencer ao intent-filter MAIN da MainActivity.
    # Uma busca global pode passar por causa de outra Activity e ocultar o app
    # no launcher de celulares.
    activity_pattern = re.compile(r"<activity\b[^>]*>.*?</activity>", re.DOTALL)
    main_activity = next(
        (
            match
            for match in activity_pattern.finditer(xml)
            if re.search(
                r"""android:name\s*=\s*["'][^"']*MainActivity["']""",
                match.group(0),
            )
        ),
        None,
    )
    if main_activity is None:
        fail("Activity MainActivity não encontrada")

    activity_xml = main_activity.group(0)
    intent_filter = re.compile(
        r"<intent-filter\b[^>]*>.*?</intent-filter>", re.DOTALL
    )
    main_action = re.compile(
        r"""android:name\s*=\s*["']android.intent.action.MAIN["']"""
    )
    main_filters = [
        match
        for match in intent_filter.finditer(activity_xml)
        if main_action.search(match.group(0))
    ]
    if not main_filters:
        fail("intent-filter MAIN não encontrado na MainActivity")

    for match in reversed(main_filters):
        filter_xml = match.group(0)
        for category_name, category in (
            ("android.intent.category.LAUNCHER", LAUNCHER),
            ("android.intent.category.LEANBACK_LAUNCHER", LEANBACK),
        ):
            category_pattern = re.compile(
                rf"""android:name\s*=\s*["']{re.escape(category_name)}["']"""
            )
            if not category_pattern.search(filter_xml):
                filter_xml = re.sub(
                    r"</intent-filter>",
                    f"                {category}\n            </intent-filter>",
                    filter_xml,
                    count=1,
                )
        activity_xml = (
            activity_xml[: match.start()]
            + filter_xml
            + activity_xml[match.end() :]
        )

    for category_name in (
        "android.intent.category.LAUNCHER",
        "android.intent.category.LEANBACK_LAUNCHER",
    ):
        category_pattern = re.compile(
            rf"""android:name\s*=\s*["']{re.escape(category_name)}["']"""
        )
        if not any(
            category_pattern.search(match.group(0))
            for match in intent_filter.finditer(activity_xml)
            if main_action.search(match.group(0))
        ):
            fail(
                f"categoria {category_name} ausente do intent-filter MAIN da MainActivity"
            )

    xml = (
        xml[: main_activity.start()]
        + activity_xml
        + xml[main_activity.end() :]
    )

    application_has_banner = re.search(
        r"<application\b[^>]*\bandroid:banner=",
        xml,
    )
    if application_has_banner is None:
        xml, count = re.subn(
            r"<application\b",
            '<application android:banner="@drawable/banner"',
            xml,
            count=1,
        )
        if count == 0:
            fail("tag <application> não encontrada")

    # Confere o resultado antes de gravar.
    for needle in (
        'android:name="android.software.leanback"',
        'android:name="android.hardware.touchscreen"',
        LAUNCHER,
        LEANBACK,
        'android:banner="@drawable/banner"',
    ):
        if needle not in xml:
            fail(f"não foi possível inserir: {needle}")

    manifest.write_text(xml, encoding="utf-8")

    drawable = manifest.parent / "res" / "drawable"
    drawable.mkdir(parents=True, exist_ok=True)
    banner_src = pathlib.Path(__file__).parent / "Cinehub.png"
    (drawable / "banner.png").write_bytes(banner_src.read_bytes())
    print(f"AndroidManifest ajustado para TV: {manifest}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
