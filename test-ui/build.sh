#!/bin/sh
# Build the component instrumentation in isolation, without the release identity.
set -eu
cd "$(dirname "$0")/.."
mkdir -p build
work=$(mktemp -d build/components.XXXXXX)
trap 'rm -rf "$work"' EXIT
cp -R src res AndroidManifest.xml build.sh "$work/"
cp tests/ComponentSmoke.java "$work/src/com/dsh/jmdown/standalone/"
(
    cd "$work"
    unset JM_KEYSTORE JM_KEY_ALIAS JM_KS_PASS JM_KEY_PASS
    python3 - <<'PY'
import xml.etree.ElementTree as ET
from pathlib import Path
android = '{http://schemas.android.com/apk/res/android}'
ET.register_namespace('android', android[1:-1])
manifest = ET.parse('AndroidManifest.xml')
root = manifest.getroot()
for permission in root.findall('uses-permission'):
    # Only the offline self-test needs a foreground service and wake lock.
    if permission.get(android+'name') not in {
        'android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_DATA_SYNC',
        'android.permission.WAKE_LOCK'
    }:
        root.remove(permission)
package = 'com.dsh.jmdown.standalone.components'
ET.SubElement(root, 'instrumentation', {android+'name': 'com.dsh.jmdown.standalone.ComponentSmoke',
                                      android+'targetPackage': package})
manifest.write('AndroidManifest.xml', encoding='utf-8', xml_declaration=True)
build = Path('build.sh')
build.write_text(build.read_text().replace('--manifest AndroidManifest.xml',
    '--rename-manifest-package ' + package + ' --manifest AndroidManifest.xml'))
PY
    sh build.sh
)
cp "$work/build/JM下载独立版.apk" build/test-ui.apk
