"""Check Play's separate manifests before bundletool fuses them into a universal APK."""

import subprocess
import sys
import xml.etree.ElementTree as ET


bundletool, bundle = sys.argv[1:]
android = "{http://schemas.android.com/apk/res/android}"
service = "com.google.mlkit.common.internal.MlKitComponentDiscoveryService"


def discovery_services(module):
    manifest = subprocess.check_output([
        "java", "-jar", bundletool, "dump", "manifest", f"--bundle={bundle}", f"--module={module}",
    ])
    return ET.fromstring(manifest).findall(f"./application/service[@{android}name='{service}']")


if discovery_services("translation_runtime"):
    sys.exit("The translation split can shadow ML Kit's base discovery service")

base = discovery_services("base")
if len(base) != 1 or base[0].get(android + "splitName"):
    sys.exit("ML Kit needs one discovery service owned by the base APK")

required = {
    "com.google.mlkit.common.internal.CommonComponentRegistrar",
    "com.google.mlkit.nl.translate.NaturalLanguageTranslateRegistrar",
    "com.google.mlkit.nl.languageid.bundled.internal.ThickLanguageIdRegistrar",
    "com.google.mlkit.nl.languageid.internal.LanguageIdRegistrar",
}
registered = {
    entry.get(android + "name") for entry in base[0].findall("meta-data")
    if entry.get(android + "value") == "com.google.firebase.components.ComponentRegistrar"
}
missing = {name for name in required if f"com.google.firebase.components:{name}" not in registered}
if missing:
    sys.exit(f"Missing ML Kit registrars in the base APK: {sorted(missing)}")
