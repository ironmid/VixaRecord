"""Validate the VixaRecord APK, release tag, test reports and store metadata."""
import argparse
import json
import os
import re
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / 'app/build'
OUTPUT = BUILD / 'outputs/apk/release'
APP_ID = 'io.github.midvella.vixarecord'
SOURCE = 'https://github.com/midvella/VixaRecord'


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check_tests():
    passed = 0
    for report in (BUILD / 'test-results').glob('test*UnitTest/TEST-*.xml'):
        suite = ElementTree.parse(report).getroot()
        require(int(suite.attrib['failures']) == int(suite.attrib['errors']) == 0,
                f'Test failures in {report.name}')
        passed += int(suite.attrib['tests']) - int(suite.attrib.get('skipped', 0))
    require(passed > 0, 'No completed unit tests found')
    print(f'{passed} unit tests passed')


def verify(ci):
    metadata = json.loads((OUTPUT / 'output-metadata.json').read_text())
    require(metadata['applicationId'] == APP_ID and metadata['variantName'] == 'release',
            'Unexpected application ID or build variant')
    artifact, = metadata['elements']
    name, code = artifact['versionName'], artifact['versionCode']
    tag = f'v{name}'
    require(re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag), 'Expected a stable version number')
    require(artifact['outputFile'] == 'app-release-unsigned.apk' and
            (OUTPUT / artifact['outputFile']).stat().st_size > 0, 'Expected a single unsigned APK')
    if os.environ.get('GITHUB_REF_TYPE') == 'tag':
        require(os.environ.get('GITHUB_REF_NAME') == tag, f'The release tag must be {tag}')

    recipe = (ROOT / 'distribution/fdroid' / f'{APP_ID}.yml').read_text().splitlines()
    brand = ElementTree.parse(ROOT / 'app/src/main/res/values/brand.xml')
    require(brand.findtext("string[@name='source']") == SOURCE, 'Unexpected in-app source URL')
    for line in (f'SourceCode: {SOURCE}', f'Repo: {SOURCE}.git',
                 f'CurrentVersion: {name}', f'CurrentVersionCode: {code}',
                 f'    commit: {tag}', f'  - versionName: {name}', f'    versionCode: {code}'):
        require(line in recipe, f'Missing F-Droid metadata: {line}')

    notes = []
    for locale, heading in (('tr-TR', 'Türkçe'), ('en-US', 'English')):
        folder = ROOT / 'metadata' / locale
        short = (folder / 'short_description.txt').read_text().strip()
        require(0 < len(short) < 80 and not short.endswith('.'), f'Invalid {locale} summary')
        require(0 < len((folder / 'full_description.txt').read_text().strip()) <= 4000,
                f'Invalid {locale} description')
        changes = (folder / f'changelogs/{code}.txt').read_text().strip()
        require(0 < len(changes) <= 500, f'Invalid {locale} changelog for version code {code}')
        require(len(list((folder / 'images/phoneScreenshots').glob('*.png'))) >= 2,
                f'Missing {locale} screenshots')
        notes.append(f'## {heading}\n\n{changes}')
    require((ROOT / 'metadata/en-US/images/icon.png').is_file(), 'Missing icon')
    manifest = ElementTree.parse(ROOT / 'app/src/main/AndroidManifest.xml')
    permissions = {p.attrib['{http://schemas.android.com/apk/res/android}name']
                   for p in manifest.findall('uses-permission')}
    require('android.permission.INTERNET' not in permissions, 'Unexpected internet permission')
    if ci:
        check_tests()
        (OUTPUT / 'release-notes.md').write_text('\n\n'.join(notes) + '\n')
    print(f'{APP_ID} {tag} ({code}) verified')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--ci', action='store_true', help='Require tests and write release notes')
    verify(parser.parse_args().ci)
