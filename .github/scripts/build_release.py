#!/usr/bin/env python3
"""Freeze branch revisions, build a bounded matrix and publish a complete GitHub release."""
import argparse
import base64
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tomllib
import time
import tempfile
from urllib.parse import quote
import zipfile

DEFAULT_BRANCH = '26.4'
LEGACY_BRANCHES = {'26.2', '26.1', '1.21.1', '1.21.6-1.21.8', '1.21.9-1.21.10', '1.21.11', 'plugin'}
PREVIOUS_BRANCHES = LEGACY_BRANCHES | {'26.3'}
BRANCHES = PREVIOUS_BRANCHES | {DEFAULT_BRANCH}
LUMEN_REPOSITORY = 'https://github.com/MOPELotus/ModernUI-MC-Lumen.git'
# Historical .13 joint-development source; current released revisions use public assets.
LUMEN_26_4_HOST = {'sha': '2dbca9b2e2d830ec229cf02ac57a6ab98f9174d5',
                   'revision': '26.4-3.13.0.13'}
MODULES = {'fabric', 'neoforge', 'paper', 'velocity', 'bungeecord'}
VERSION = re.compile(r'[0-9]+(?:\.[0-9]+){2,3}(?:-[A-Za-z0-9.-]+)?\Z')
SHA = re.compile(r'[0-9a-f]{40}\Z')

# Independent ports are built from reviewed immutable source, never a moving branch.
MODERNUI_REPOSITORY = 'https://github.com/MOPELotus/ModernUI-MC.git'
MODERNUI_HOSTS = {
    '1.21.9': '27d9e8da3cf005515f8345608077608dd9c98f0c',
    '1.21.10': 'a52dbcb619dcd0f5bc111da4cae591a4e7fc1311',
    '1.21.11': 'f390f2b5d353e8c64471e2297577a34d42c011b1',
}


HOTFIX_SCOPE = 'modernui-1.3.1.1'
HOTFIX_BRANCHES = {'1.21.9-1.21.10', '1.21.11'}
HOTFIX_TAG = 'v1.3.1.1'


def release_rows(manifest):
    rows = manifest['entries']
    scope = manifest.get('release_scope', 'full')
    require(scope in ('full', HOTFIX_SCOPE), 'Unsupported release scope')
    if scope == 'full':
        return [row for row in rows if row['publish']]
    validate_matrix(rows, allow_legacy=True)
    require(all(r.get('distribution', 'standard') == 'standard' for r in rows), 'Scoped release requires standard builds')
    require(all(len({r['sha'] for r in rows if r['branch'] == branch}) == 1 for branch in {r['branch'] for r in rows}),
            'Scoped endpoints disagree on frozen source')
    require(manifest.get('tag') == HOTFIX_TAG and manifest.get('distribution', 'standard') == 'standard',
            'Invalid scoped release tag or distribution')
    require(SHA.fullmatch(manifest.get('controller', '')) and
            manifest['controller'] == next(r['sha'] for r in rows if r['branch'] == controller_branch(rows)),
            'Scoped controller differs from frozen source')
    require(all(r['version'] == '1.3.1' for r in rows if r['branch'] not in HOTFIX_BRANCHES),
            'Scoped release changes an unrelated branch version')
    require({r['id'] for r in rows if r['publish'] and r['branch'] in HOTFIX_BRANCHES} == {'1.21.10', '1.21.11'},
            'Scoped distribution endpoints differ')
    selected = [r for r in rows if r['branch'] in HOTFIX_BRANCHES]
    endpoint_branches = {'1.21.9': '1.21.9-1.21.10', '1.21.10': '1.21.9-1.21.10', '1.21.11': '1.21.11'}
    require({r['id']: r['branch'] for r in selected} == endpoint_branches, 'Scoped endpoint branch mapping differs')
    require(all(r['range'] == ('1.21.9-1.21.10' if r['branch'] == '1.21.9-1.21.10' else '1.21.11')
                for r in selected), 'Scoped Minecraft range differs')
    require({r['id'] for r in selected} == {'1.21.9', '1.21.10', '1.21.11'} and
            all(r['version'] == HOTFIX_TAG[1:] and r.get('modernui_host') == modernui_host(r) for r in selected),
            'Scoped release sources or versions differ')
    return [r for r in selected if r['publish']]


def scoped_release_notes(manifest):
    if manifest.get('release_scope') != HOTFIX_SCOPE:
        return None
    path = Path('.github/release-notes/1.3.1.1.md')
    require(path.is_file() and not path.is_symlink(), 'Missing reviewed scoped release notes')
    text = path.read_text()
    require(text.strip(), 'Empty reviewed scoped release notes')
    return text


def lumen_dependency_version(revision):
    """Recognize Lumen coordinates from its first release onward, without an upper pin."""
    if not isinstance(revision, str) or len(revision) > 128:
        return None
    match = re.fullmatch(r'[0-9]+(?:\.[0-9]+){1,2}-([0-9]+(?:\.[0-9]+){2,3})', revision)
    if not match:
        return None
    version = match[1]
    pieces = version.split('.')
    if any(len(piece) > 1 and piece.startswith('0') for piece in pieces):
        return None
    components = tuple(map(int, pieces)) + (0,) * (4 - len(pieces))
    return version if components >= (3, 13, 0, 10) else None


def modernui_host(row):
    if row['branch'] == '26.4' and row.get('properties', {}).get('modernui_fork_version') == LUMEN_26_4_HOST['revision']:
        return dict(LUMEN_26_4_HOST)
    if lumen_dependency_version(row.get('properties', {}).get('modernui_fork_version', '')):
        return None  # Lumen is consumed from its immutable public release.
    if row['branch'] not in {'1.21.9-1.21.10', '1.21.11'}:
        return None
    require(row['id'] in MODERNUI_HOSTS, 'Unsupported ModernUI endpoint')
    return {'sha': MODERNUI_HOSTS[row['id']], 'revision': row['id'] + '-3.13.0.9'}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def run(*args, cwd=None):
    return subprocess.check_output(args, cwd=cwd, text=True).strip()


def api(repo, path):
    for attempt in range(4):
        try:
            return json.loads(run('gh', 'api', f'repos/{repo}/{path}'))
        except subprocess.CalledProcessError:
            if attempt == 3:
                raise
            time.sleep(2 ** attempt)



def properties(text):
    return {k.strip(): v.strip() for line in text.splitlines()
            if line.strip() and not line.lstrip().startswith('#') and '=' in line
            for k, v in [line.split('=', 1)]}


def load_json(path):
    return json.loads(Path(path).read_text())


def dump(path, value):
    Path(path).write_text(json.dumps(value, indent=2, ensure_ascii=False) + '\n')


def digest(path):
    with Path(path).open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def validate_row(row):
    require(row.get('distribution', 'standard') in ('standard', 'cf'), 'Invalid distribution')
    require(row['branch'] in BRANCHES, 'Unsupported source branch')
    require(re.fullmatch(r'[0-9.]+|plugin', row['id']), 'Invalid build ID')
    require(set(row['modules']) <= MODULES and len(set(row['modules'])) == len(row['modules']), 'Invalid modules')
    expected = {'paper', 'velocity', 'bungeecord'} if row['branch'] == 'plugin' else {'fabric', 'neoforge'}
    require(set(row['modules']) == expected, 'Incomplete loader/plugin set')
    require(isinstance(row['publish'], bool), 'publish must be boolean')
    allowed = {'minecraft_version', 'fabric_api_version', 'neoforge_version', 'fancymodloader_version',
               'modernui_mc_version', 'modernui_fabric_version', 'modernui_neoforge_version', 'modernui_fork_version'}
    require(set(row['properties']) <= allowed, 'Unrecognized build property')
    for value in row['properties'].values():
        require(isinstance(value, str) and re.fullmatch(r'[A-Za-z0-9.+_-]+', value), 'Invalid property value')
    if 'modernui_host' in row:
        require(modernui_host(row) is not None and row['modernui_host'] == modernui_host(row), 'Unreviewed ModernUI source')
    if 'sha' in row:
        require(SHA.fullmatch(row['sha']) and VERSION.fullmatch(row['version']), 'Invalid revision/version')
        require(not re.search(r'-cf(?:\.[0-9]+)?$', row['version']), 'Base version must not include the distribution suffix')
        require(re.fullmatch(r'[0-9.-]*', row['range']), 'Invalid Minecraft version range')
    if 'release_source_sha' in row:
        require(row.get('distribution') == 'cf' and row['branch'] != 'plugin' and
                isinstance(row['release_source_sha'], str) and SHA.fullmatch(row['release_source_sha']),
                'Invalid CF release source revision')


def validate_matrix(rows, *, allow_legacy=False):
    # Historical releases remain usable for platform preparation and retries.
    # New plans, bundles and GitHub releases always require the current matrix.
    observed = {r['branch'] for r in rows}
    branches = next((known for known in (LEGACY_BRANCHES, PREVIOUS_BRANCHES)
                     if allow_legacy and observed == known), BRANCHES)
    patch = [r for r in rows if r['id'] == '26.4.1']
    if DEFAULT_BRANCH in branches and (patch or not allow_legacy):
        require(len(patch) == 1 and patch[0]['branch'] == DEFAULT_BRANCH and not patch[0]['publish']
                and patch[0]['properties'].get('minecraft_version') == '26.4.1',
                'Missing or invalid 26.4.1 compatibility build')
    require(len(rows) == len(branches) + 5 + len(patch), 'Incomplete client endpoint matrix')
    require(len({row['id'] for row in rows}) == len(rows), 'Duplicate build ID')
    require({row['branch'] for row in rows} == branches, 'Incomplete branch matrix')
    for row in rows:
        validate_row(row)
    require(len({row.get('distribution', 'standard') for row in rows}) == 1, 'Mixed distributions')
    published = [row for row in rows if row['publish']]
    require(len(published) == len(branches) and {row['branch'] for row in published} == branches,
            'Each branch needs exactly one distribution build')


def artifact_count(rows):
    return sum(len(row['modules']) for row in rows if row['publish'])


def controller_branch(rows):
    # Historical bundles retain their original controller after default-branch migrations.
    return next(branch for branch in (DEFAULT_BRANCH, '26.3', '26.2')
                if any(row['branch'] == branch for row in rows))


def release_target(manifest):
    rows = manifest['entries']
    validate_matrix(rows, allow_legacy=True)
    if manifest.get('release_scope', 'full') != 'full':
        release_rows(manifest)
        return manifest['controller']
    branch = controller_branch(rows)
    return next(row['sha'] for row in rows if row['branch'] == branch)


def release_requested(event, ref, requested):
    if event == 'push' and ref.startswith('refs/tags/v'):
        return True
    if requested:
        require(event == 'workflow_dispatch' and ref == 'refs/heads/' + DEFAULT_BRANCH, 'Manual publishing requires the default branch')
        return True
    return False


def plan():
    repo = os.environ['GITHUB_REPOSITORY']
    event, ref = os.environ['GITHUB_EVENT_NAME'], os.environ['GITHUB_REF']
    publish = release_requested(event, ref, os.environ.get('PUBLISH_REQUESTED') == 'true')
    scope = os.environ.get('RELEASE_SCOPE', 'full')
    require(scope in ('full', HOTFIX_SCOPE), 'Unsupported release scope')
    require(scope == 'full' or (event == 'workflow_dispatch' and ref == 'refs/heads/' + DEFAULT_BRANCH),
            'Scoped release requires explicit default-branch dispatch')
    distribution = os.environ.get('BUILD_DISTRIBUTION', 'standard')
    require(distribution in ('standard', 'cf'), 'Invalid distribution')
    require(not publish or distribution == 'standard', 'CF workflow builds are review artifacts only')
    rows = load_json('.github/build-matrix.json')
    validate_matrix(rows)
    source_branch = os.environ.get('GITHUB_BASE_REF') if event == 'pull_request' else ref.removeprefix('refs/heads/')
    if ref.startswith('refs/tags/'):
        source_branch = DEFAULT_BRANCH
    revisions = {}
    for branch in sorted(BRANCHES):
        sha = (os.environ['GITHUB_SHA'] if branch == source_branch else
               api(repo, f'git/ref/heads/{quote(branch, safe="")}')['object']['sha'])
        require(SHA.fullmatch(sha), 'Invalid source commit')
        encoded = api(repo, f'contents/gradle.properties?ref={sha}')['content']
        props = properties(base64.b64decode(encoded).decode())
        revisions[branch] = {'sha': sha, 'version': props['mod_version'],
                             'range': '' if branch == 'plugin' else props['minecraft_version_range'],
                             'lumen_revision': props.get('modernui_fork_version', '')}
    for row in rows:
        revision = dict(revisions[row['branch']])
        lumen_revision = revision.pop('lumen_revision')
        row.update(revision)
        if lumen_dependency_version(lumen_revision):
            for key in list(row['properties']):
                if key.startswith('modernui_'):
                    del row['properties'][key]
            row['properties']['modernui_fork_version'] = (row['id'] + '-' + lumen_revision.rsplit('-', 1)[1]
                if row['branch'] == '1.21.9-1.21.10' else lumen_revision)
        row['distribution'] = distribution
        host = modernui_host(row)
        if host:
            row['modernui_host'] = host
    validate_matrix(rows)
    version = revisions[DEFAULT_BRANCH]['version']
    tag = 'v' + version + ('-cf' if distribution == 'cf' else '')
    if scope != 'full':
        require(distribution == 'standard', 'Scoped release requires standard distribution')
        tag = HOTFIX_TAG
    if publish and scope == 'full':
        require(all(row['version'] == version for row in rows), 'Release versions must match on all source branches')
        require(not ref.startswith('refs/tags/') or ref == 'refs/tags/' + tag, 'Tag does not match mod_version')
    controller = run('git', 'rev-parse', 'HEAD')
    manifest = {'repository': repo, 'controller': controller, 'tag': tag, 'publish': publish,
                'distribution': distribution,
                'run_id': os.environ['GITHUB_RUN_ID'], 'entries': rows}
    if scope != 'full':
        manifest['release_scope'] = scope
        release_rows(manifest)
    import companion_release
    if companion_release.allowed(manifest):
        service_sha = api(repo, 'git/ref/heads/companion')['object']['sha']
        require(SHA.fullmatch(service_sha), 'Invalid Companion source commit')
        encoded = api(repo, f'contents/gradle.properties?ref={service_sha}')['content']
        service_version = properties(base64.b64decode(encoded).decode())['version']
        manifest['companion'] = dict(branch='companion', sha=service_sha, version=service_version)
        companion_release.validate_source(manifest['companion'])
    dump('build-plan.json', manifest)
    with Path(os.environ['GITHUB_OUTPUT']).open('a') as out:
        out.write('matrix=' + json.dumps({'include': rows}, separators=(',', ':')) + '\n')
        out.write(f'controller={controller}\npublish={str(publish).lower()}\ntag={tag}\n')
        out.write('companion=' + json.dumps(manifest.get('companion'), separators=(',', ':')) + '\n')


def artifact_version(row):
    suffix = ('-cf' if row['branch'] == 'plugin' else '-cf.1') if row.get('distribution', 'standard') == 'cf' else ''
    return row['version'] + suffix + ('+' + row['range'] if row['range'] else '')


def filename(row, module):
    validate_row(row)
    return f'musichud-tuneweave-{module}-{artifact_version(row)}.jar'


def verify_cf_contents(jar, depth=0):
    require(depth <= 8, 'Excessive nested archives')
    forbidden = (b'ServiceUpdateService', b'ServiceUpdateUi', b'ServiceUpdateCompatibility', b'DownloadSourceUi',
                 b'CompanionReleaseInstaller', b'ManagedCompanionProcess', b'CompanionSettingsFile', b'CompanionServiceManager', b'companion-latest.json', b'DownloadSources', b'TuneWeaveCompatibility', b'ModServiceCompatibility', b'ServiceReleaseProfiles',
                 b'ServiceUpdateHealth', b'ApiServerManager', b'SodaSignerSupport', b'SodaSignerProcess',
                 b'musichud_tuneweave.update.service.', b'service_profiles=', b'UpdateInstaller', b'UpdateBackupCleanup', b'installer.jar', b'ApiServerFetcher', b'ApiBinaryUpdateService', b'ApiDownloadSession',
                 b'release-manifest.json', b'NeteaseCloudMusicApiEnhanced/api-enhanced/releases')
    youtube = (b'com/sedmelluq/discord/lavaplayer/source/youtube/',
               b'com.sedmelluq.discord.lavaplayer.source.youtube.',
               b'com/sedmelluq/discord/lavaplayer/source/AudioSourceManagers')
    for entry in jar.infolist():
        if entry.is_dir():
            continue
        content = jar.read(entry)
        require(not any(value in content or value in entry.filename.encode() for value in forbidden),
                'Acquisition code in CF artifact')
        require(not any(value in content or value in entry.filename.encode() for value in youtube),
                'Unused YouTube implementation or reference in CF artifact')
        require(not re.search(r'\.(exe|bat|cmd|ps1|sh)$', entry.filename, re.I), 'Standalone program/script in CF artifact')
        if entry.filename.endswith('.jar'):
            with zipfile.ZipFile(io.BytesIO(content)) as nested:
                verify_cf_contents(nested, depth + 1)


def verify_client_update_identity(jar, row, module):
    # 1.3.1 introduced the controlled client/service declaration. Historical
    # bundles remain usable; this is a format boundary, not a release whitelist.
    controlled = tuple(map(int, row['version'].split('-', 1)[0].split('.'))) >= (1, 3, 1)
    entry = 'META-INF/musichud-update.properties'
    if entry not in jar.namelist():
        require(not controlled, 'Missing client update identity')
        return
    require(jar.namelist().count(entry) == 1, 'Duplicate client update identity entry')
    require(jar.getinfo(entry).file_size <= 4096, 'Oversized client update identity')
    text = jar.read(entry).decode('utf-8')
    fields = properties(text)
    keys = [line.split('=', 1)[0].strip() for line in text.splitlines()
            if line.strip() and not line.lstrip().startswith('#') and '=' in line]
    require(len(keys) == len(set(keys)), 'Duplicate client update identity field')
    games = row['range'].split('-')
    if games == ['1.21.6', '1.21.8']:
        games = ['1.21.6', '1.21.7', '1.21.8']
    elif games == ['26.1', '26.1.2']:
        games = ['26.1', '26.1.1', '26.1.2']
    expected = dict(id='musichud_tuneweave', version=artifact_version(row),
                    distribution=row.get('distribution', 'standard'), loader=module, minecraft=','.join(games))
    require(all(fields.get(key) == value for key, value in expected.items()), 'Client update identity mismatch')
    if row.get('distribution', 'standard') == 'cf':
        require('service_profiles' not in fields, 'Service profile declaration in CF identity')
    elif 'service_profiles' in fields:
        profiles = fields['service_profiles'].split(',')
        require(0 < len(profiles) <= 16 and len(set(profiles)) == len(profiles)
                and all(re.fullmatch(r'[a-z0-9][a-z0-9._-]{0,63}', profile) for profile in profiles),
                'Invalid client service profiles')
    else:
        require(not controlled, 'Missing client service profiles')


def verify_jar(path, row, module):
    validate_row(row)
    expected_version = artifact_version(row)
    with zipfile.ZipFile(path) as jar:
        require(jar.testzip() is None, 'Corrupt JAR')
        names = jar.namelist()
        marker = properties(jar.read('META-INF/musichud-distribution.properties').decode())
        require(marker == {'distribution': row.get('distribution', 'standard'), 'version': expected_version},
                'Distribution marker mismatch')
        if module in ('fabric', 'neoforge'):
            verify_client_update_identity(jar, row, module)
        if marker['distribution'] == 'cf':
            verify_cf_contents(jar)
        require(any(n.startswith('indi/mopelotus/musichud/') and n.endswith('.class') for n in names), 'Missing project classes')
        require(not any(n.startswith(('.codex-local/', 'docs/verification/')) or n.endswith('AGENTS.md') for n in names), 'Internal files in JAR')
        if module == 'fabric':
            meta = json.loads(jar.read('fabric.mod.json'))
            require(meta['id'] == 'musichud_tuneweave' and meta['version'] == expected_version, 'Fabric metadata mismatch')
        elif module == 'neoforge':
            meta = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
            require(any(m['modId'] == 'musichud_tuneweave' and m['version'] == expected_version for m in meta['mods']), 'NeoForge metadata mismatch')
        elif module == 'velocity':
            meta = json.loads(jar.read('velocity-plugin.json'))
            require(meta['id'] == 'musichud_tuneweave' and meta['version'] == expected_version, 'Velocity metadata mismatch')
        else:
            text = jar.read('plugin.yml' if module == 'paper' else 'bungee.yml').decode()
            match = re.search(r'^version:\s*[\'\"]?([^\'\"\r\n]+)', text, re.M)
            require(match and match[1].strip() == expected_version, 'Plugin metadata mismatch')


def verify_cf_source(source, row):
    if 'release_source_sha' not in row:
        return
    base = row['release_source_sha']
    subprocess.run(['git', 'merge-base', '--is-ancestor', base, row['sha']], cwd=source, check=True)
    paths = set(run('git', 'diff', '--name-only', base, row['sha'], cwd=source).splitlines())
    packaging = {'gradle/distribution.gradle', 'gradle/verify-distribution.gradle', 'gradle/CfAudioSmoke.java'}
    require(packaging <= paths and all(p in packaging or p.startswith('.github/') for p in paths),
            'CF source override must contain only the reviewed packaging fix and automation')


def verify_modernui_jar(path, endpoint, loader, font_variant='standard'):
    require(font_variant in ('standard', 'misans'), 'Invalid ModernUI font edition')
    suffix = 'universal-misans' if font_variant == 'misans' else 'universal'
    require(path.is_file() and not path.is_symlink(), 'Missing or unsafe ModernUI artifact')
    require(path.name == f'ModernUI-{loader}-{endpoint}-3.13.0.9-{suffix}.jar', 'ModernUI filename mismatch')
    upper = {'1.21.9': '1.21.10', '1.21.10': '1.21.11', '1.21.11': '1.21.12'}[endpoint]
    with zipfile.ZipFile(path) as jar:
        require(jar.testzip() is None, 'Corrupt ModernUI artifact')
        manifest = jar.read('META-INF/MANIFEST.MF').decode()
        require('ModernUI-Font-Variant: ' + font_variant in manifest.splitlines(), 'Wrong ModernUI font variant')
        if loader == 'Fabric':
            meta = json.loads(jar.read('fabric.mod.json'))
            require(meta['id'] == 'modernui' and meta['version'] == '3.13.0.9', 'ModernUI metadata mismatch')
            require(meta['depends']['minecraft'] == f'>={endpoint} <{upper}', 'ModernUI Minecraft range mismatch')
        else:
            meta = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
            require(any(m['modId'] == 'modernui' and m['version'] == '3.13.0.9' for m in meta['mods']),
                    'ModernUI metadata mismatch')
            dependencies = meta['dependencies']['modernui']
            require(any(d['modId'] == 'minecraft' and d['versionRange'].replace(' ', '') == f'[{endpoint},{upper})'
                        for d in dependencies), 'ModernUI Minecraft range mismatch')


def verify_modernui_releases(manifest):
    """Verify public fork dependencies before publishing any scoped client files."""
    require(manifest.get('release_scope') == HOTFIX_SCOPE, 'Expected scoped ModernUI release')
    release_rows(manifest)
    repo = 'MOPELotus/ModernUI-MC'
    verified = {}
    with tempfile.TemporaryDirectory() as directory:
        for endpoint, sha in MODERNUI_HOSTS.items():
            revision = endpoint + '-3.13.0.9'
            info = api(repo, 'releases/tags/' + revision)
            require(info.get('draft') is False and info.get('tag_name') == revision and
                    api(repo, 'commits/' + revision)['sha'] == sha, 'ModernUI release source mismatch')
            assets = info['assets']
            expected = {f'ModernUI-{loader}-{revision}-{variant}.jar': (loader, variant)
                        for loader in ('Fabric', 'NeoForge') for variant in ('universal', 'universal-misans')}
            require(all(sum(a['name'] == name for a in assets) == 1 for name in expected),
                    'Missing or duplicate ModernUI release assets')
            hashes = {}
            for name, (loader, variant) in expected.items():
                asset = next(a for a in assets if a['name'] == name)
                require(isinstance(asset.get('digest'), str) and
                        re.fullmatch(r'sha256:[0-9a-f]{64}', asset['digest']), 'Missing ModernUI asset checksum')
                subprocess.run(['gh', 'release', 'download', revision, '--repo', repo, '--dir', directory,
                                '--pattern', name], check=True)
                path = Path(directory) / name
                require(digest(path) == asset['digest'][7:], 'ModernUI release checksum mismatch')
                verify_modernui_jar(path, endpoint, loader, 'misans' if variant == 'universal-misans' else 'standard')
                hashes[name] = asset['digest'][7:]
            verified[revision] = {'sha': sha, 'assets': hashes}
    print('Verified public ModernUI release sources and all twelve dependency assets.')
    return verified


def verify_lumen_jar(path, endpoint, loader, version):
    require(path.is_file() and not path.is_symlink(), 'Missing Lumen build')
    expected = f'ModernUI-Lumen-{loader}-{endpoint}-{version}-universal.jar'
    require(path.name == expected, 'Lumen artifact identity mismatch')
    with zipfile.ZipFile(path) as jar:
        require('icyllis/modernui/mc/UIManager.class' in jar.namelist(), 'Missing Lumen UI host')
        if loader == 'Fabric':
            meta = json.loads(jar.read('fabric.mod.json'))
            require(meta.get('id') == 'modernui' and meta.get('version') == version and
                    meta.get('name') == 'ModernUI Lumen' and
                    meta.get('contact', {}).get('sources') == LUMEN_REPOSITORY.removesuffix('.git'),
                    'Lumen Fabric identity mismatch')
            require(meta['depends']['minecraft'] == '~' + endpoint, 'Lumen Minecraft range mismatch')
        else:
            meta = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
            require(any(mod.get('modId') == 'modernui' and mod.get('version') == version and
                        mod.get('displayName') == 'ModernUI Lumen' and
                        mod.get('displayURL') == LUMEN_REPOSITORY.removesuffix('.git') for mod in meta['mods']),
                    'Lumen NeoForge identity mismatch')
            major, minor = endpoint.split('.')
            upper = major + '.' + str(int(minor) + 1)
            require(any(dep.get('modId') == 'minecraft' and
                        dep.get('versionRange', '').replace(' ', '') == f'[{endpoint},{upper})'
                        for dep in meta['dependencies']['modernui']), 'Lumen Minecraft range mismatch')


def prepare_modernui(source, row):
    host = row['modernui_host']
    require(host == modernui_host(row), 'Unreviewed ModernUI source')
    props = properties((source / 'gradle.properties').read_text()) | row['properties']
    require(props.get('modernui_fork_version') == host['revision'], 'ModernUI dependency revision mismatch')
    lumen = bool(lumen_dependency_version(host['revision']))
    java_major = '25' if lumen else '21'
    java = Path(os.environ.get('JAVA_HOME_' + java_major + '_X64', ''))
    require(java.is_absolute() and (java / 'bin/java').is_file() and (java / 'release').is_file() and
            re.search(r'^JAVA_VERSION="' + java_major + r'(?:[."])', (java / 'release').read_text(), re.M),
            'JDK ' + java_major + ' is required for ModernUI')
    repository = LUMEN_REPOSITORY if lumen else MODERNUI_REPOSITORY
    prefix = 'ModernUI-Lumen' if lumen else 'ModernUI'
    def verify(path, loader):
        if lumen:
            verify_lumen_jar(path, row['id'], loader, lumen_dependency_version(host['revision']))
        else:
            verify_modernui_jar(path, row['id'], loader)
    folder = source.resolve().parent / '.modernui-hosts' / (host['revision'] + '-' + host['sha'])
    checkout, jars = folder / 'source', folder / 'jars'
    if not folder.exists():
        folder.mkdir(parents=True)
        subprocess.run(['git', 'init', str(checkout)], check=True)
        subprocess.run(['git', 'fetch', '--depth=1', repository, host['sha']], cwd=checkout, check=True)
        subprocess.run(['git', 'checkout', '--detach', 'FETCH_HEAD'], cwd=checkout, check=True)
        require(run('git', 'rev-parse', 'HEAD', cwd=checkout) == host['sha'], 'ModernUI checkout mismatch')
        env = os.environ | {'JAVA_HOME': str(java), 'PATH': str(java / 'bin') + os.pathsep + os.environ.get('PATH', '')}
        subprocess.run(['./gradlew', 'build', '--rerun-tasks', '--no-daemon', '--no-parallel', '--max-workers=2',
                        '-Dorg.gradle.jvmargs=-Xmx3G', '-Pfont_variant=standard'], cwd=checkout, env=env, check=True)
        jars.mkdir()
        for loader in ('Fabric', 'NeoForge'):
            name = f"{prefix}-{loader}-{host['revision']}-universal.jar"
            artifact = checkout / loader.lower() / 'build/libs' / name
            verify(artifact, loader)
            shutil.copy2(artifact, jars / name)
    require(run('git', 'rev-parse', 'HEAD', cwd=checkout) == host['sha'], 'ModernUI checkout mismatch')
    for loader in ('Fabric', 'NeoForge'):
        verify(jars / f"{prefix}-{loader}-{host['revision']}-universal.jar", loader)
    return jars


def build(source, output):
    row = json.loads(os.environ['BUILD_ENTRY'])
    validate_row(row)
    require(run('git', 'rev-parse', 'HEAD', cwd=source) == row['sha'], 'Checkout differs from frozen plan')
    verify_cf_source(source, row)
    require(properties((source / 'gradle.properties').read_text())['mod_version'] == row['version'], 'Version changed after planning')
    tasks = ['core:test'] if row['branch'] == 'plugin' else ['common:test']
    tasks += [module + ':build' for module in row['modules']]
    command = ['./gradlew', *tasks, '--rerun-tasks', '--no-daemon', '--no-parallel', '--max-workers=2',
               '-Dorg.gradle.jvmargs=-Xmx4G', '--console=plain']
    command += [f'-P{k}={v}' for k, v in sorted(row['properties'].items())]
    if 'modernui_host' in row:
        property_name = 'modernui_artifact_dir' if lumen_dependency_version(row['modernui_host']['revision']) else 'modernuiForkDirectory'
        command += ['-P' + property_name + '=' + str(prepare_modernui(source, row))]
    command += ['-Pdistribution=' + row.get('distribution', 'standard')]
    subprocess.run(command, cwd=source, check=True)
    output.mkdir(parents=True, exist_ok=False)
    artifacts = []
    for module in row['modules']:
        name = filename(row, module)
        source_jar = source / module / 'build/libs' / name
        verify_jar(source_jar, row, module)
        shutil.copy2(source_jar, output / name)
        artifacts.append({'name': name, 'sha256': digest(output / name), 'module': module})
    dump(output / 'build.json', {'entry': row, 'artifacts': artifacts})


def bundle(downloads, output):
    manifest = load_json(downloads / 'build-plan/build-plan.json')
    rows = manifest['entries']
    validate_matrix(rows)
    catalog_tag = manifest.get('tag')
    require(catalog_tag is None or isinstance(catalog_tag, str), 'Invalid bundle tag')
    if catalog_tag and rows[0].get('distribution') == 'cf':
        catalog_tag = catalog_tag.removesuffix('-cf')
    require(catalog_tag is None or (catalog_tag.startswith('v') and VERSION.fullmatch(catalog_tag[1:])),
            'Invalid bundle tag')
    selected_rows = release_rows(manifest)
    reviewed_notes = scoped_release_notes(manifest)
    selected_ids = {r['id'] for r in selected_rows}
    version_rows = selected_rows if manifest.get('release_scope') == HOTFIX_SCOPE else rows
    matching_versions = all('v' + row['version'] == catalog_tag for row in version_rows)
    require(not manifest.get('publish') or matching_versions, 'Mixed release versions')
    verified = []
    matrix_builds = []
    for row in rows:
        folder = downloads / ('build-' + row['id'])
        actual = load_json(folder / 'build.json')
        matrix_builds.append(actual)
        require(actual['entry'] == row, 'Artifact provenance differs from frozen plan')
        expected = {filename(row, module): module for module in row['modules']}
        require({a['name'] for a in actual['artifacts']} == set(expected)
                and len(actual['artifacts']) == len(expected), 'Incomplete or duplicate artifacts')
        require({p.name for p in folder.iterdir()} == set(expected) | {'build.json'}, 'Unexpected build artifact')
        for artifact in actual['artifacts']:
            name = artifact['name']
            require(artifact['module'] == expected[name], 'Artifact loader mismatch')
            require(digest(folder / name) == artifact['sha256'], 'Artifact checksum mismatch')
            verify_jar(folder / name, row, expected[name])
            if row['id'] in selected_ids:
                verified.append((folder / name, artifact | {'branch': row['branch'], 'sha': row['sha'], 'endpoint': row['id']}))
    count = sum(len(r['modules']) for r in selected_rows)
    require(len(verified) == count and len({a['name'] for _, a in verified}) == count, 'Incomplete or duplicate distribution JARs')
    output.mkdir(parents=True, exist_ok=False)
    for path, artifact in verified:
        shutil.copy2(path, output / artifact['name'])
    manifest['artifacts'] = [artifact for _, artifact in verified]
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        manifest['matrix_builds'] = matrix_builds
    import companion_release
    if manifest.get('companion') is not None:
        require(companion_release.allowed(manifest), 'Unexpected Companion in CF or scoped plan')
        service_folder = downloads / 'build-companion'
        metadata = companion_release.verify(service_folder, manifest['companion'])
        require({p.name for p in service_folder.iterdir()} == {metadata['archive'], 'companion-manifest.json'},
                'Unexpected Companion build files')
        shutil.copy2(service_folder / metadata['archive'], output / metadata['archive'])
        shutil.copy2(service_folder / 'companion-manifest.json', output / 'companion-manifest.json')
        dump(output / 'companion-latest.json', companion_release.catalog(metadata, manifest['tag']))
    dump(output / 'build-manifest.json', manifest)
    notes = ['Fabric and NeoForge client builds for every supported Minecraft version group, plus Paper, Velocity and BungeeCord plugins.',
             '', 'Choose the matching Minecraft version and loader. Install the ModernUI dependency described in the README.',
             'Proxy networks install the plugin only on the proxy; standalone servers use Paper.',
             '', 'All branches were built from the commit IDs in build-manifest.json. SHA256SUMS covers every attached distribution file.',
             'The Platform publishing workflow uploads verified runtime files to CurseForge and Hangar.',
             '', '| Branch | Commit |', '| --- | --- |']
    notes += [f'| {b} | `{next(r["sha"] for r in rows if r["branch"] == b)}` |' for b in sorted(BRANCHES)]
    if manifest.get('tag') in ('v1.4.0-beta.2', 'v1.4.0-beta.2-cf'):
        notes = [
            '## MusicHud TuneWeave 1.4.0 Beta 2',
            '管理员可在游戏中导入歌单和专辑，按时段与节日安排空闲播放。玩家点歌可插入队列。服务器无需运行 TuneWeave。',
            '修复 BungeeCord 切服后无法点歌的问题，改进切页模糊效果与 Vulkan 同步。QQ 音乐发行日期需要 TuneWeave 1.2.0 或更高版本。',
            'Server playlists support scheduled idle playback and player requests. Update both clients and the server or proxy.',
            'This build restores requests after BungeeCord transfers and improves frame handling and Vulkan synchronization.',
            'QQ release dates require TuneWeave 1.2.0 or later.',
            '[ModernUI Lumen 3.13.0.19](https://github.com/MOPELotus/ModernUI-MC-Lumen/releases/tag/v3.13.0.19) · '
            '[Setup and server playlists](https://github.com/MOPELotus/MusicHud-TuneWeave/blob/v1.4.0-beta.2/docs/deployment.md)',
            '', 'MusicHud by Ephern / Etern. MusicHud TuneWeave uses AGPL-3.0-only starting with this release. '
            'Beta 1 and earlier releases retain their original licenses. TuneWeave is a separate project.',
            '对应源码见下方各分支提交。 Corresponding source for each build is linked below.', '',
        ] + notes
        for row in rows:
            sha = row['sha']
            notes = [line.replace(f'`{sha}`', f'[`{sha}`](https://github.com/MOPELotus/MusicHud-TuneWeave/tree/{sha})')
                     for line in notes]
    if rows[0].get('distribution') == 'cf':
        notes += ['', 'CF review edition: connect to an existing TuneWeave service; no TuneWeave downloader or updater.',
                  'Install and start TuneWeave separately, then configure its service URL.',
                  'This build has not been approved by CurseForge. Plugin behavior is unchanged; the suffix identifies the review bundle.']
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        notes = [reviewed_notes, '',
                 'All thirteen endpoints were built and verified; matrix_builds records their frozen build provenance.',
                 'This bundle retains only the four scoped client JARs. Nonselected build files are not included for later byte verification.',
                 'Scoped publishing uploads this bundle as a draft pending runtime acceptance; publication is finalized after acceptance.',
                 'SHA256SUMS covers every attached distribution file.', '', '| Branch | Commit |', '| --- | --- |']
        notes += [f'| {b} | `{next(r["sha"] for r in rows if r["branch"] == b)}` |' for b in sorted(BRANCHES)]
    if manifest.get('companion') is not None:
        notes += ['', f'Windows x64 Companion {metadata["version"]}: `{metadata["archive"]}`.',
                  'The standard client can download and manage this desktop HUD service. Manual download is also supported.',
                  'Extract the complete archive and launch Companion/Companion.exe; retain app, runtime and licenses.',
                  'Companion is distributed on GitHub only, never CurseForge or Hangar.',
                  f'Frozen Companion source: `{manifest["companion"]["sha"]}`. Machine catalog: companion-latest.json.']
    (output / 'RELEASE_NOTES.md').write_text('\n'.join(notes) + '\n')
    for name in ('license', 'LICENSE', 'COPYING', 'COPYING.LESSER'):
        if Path(name).is_file():
            shutil.copy2(name, output / name)
    import client_updates
    # Mixed branch versions are valid CI review artifacts; updater catalogs belong
    # to a single matching release tag and must never offer mismatched versions.
    if manifest.get('tag') and matching_versions:
        edition = rows[0].get('distribution', 'standard')
        dump(output / f'client-updates-{edition}.json', client_updates.catalog(output, catalog_tag, edition))
    sums = ''.join(f'{digest(p)}  {p.name}\n' for p in sorted(output.iterdir()))
    (output / 'SHA256SUMS').write_text(sums)


def verify_bundle(folder):
    lines = (folder / 'SHA256SUMS').read_text().splitlines()
    listed = set()
    for line in lines:
        match = re.fullmatch(r'([0-9a-f]{64})  ([A-Za-z0-9_.+-]+)', line)
        require(match and match[2] not in {'.', '..', 'SHA256SUMS'}, 'Invalid checksum entry')
        sha, name = match.groups()
        require(name not in listed, 'Duplicate checksum entry')
        listed.add(name)
        require((folder / name).is_file() and digest(folder / name) == sha, 'Release checksum mismatch')
    require(listed == {p.name for p in folder.iterdir()} - {'SHA256SUMS'}, 'Unlisted release file')
    manifest = load_json(folder / 'build-manifest.json')
    validate_matrix(manifest['entries'], allow_legacy=True)
    selected = release_rows(manifest)
    expected = {filename(row, module) for row in selected for module in row['modules']}
    require(len(manifest['artifacts']) == sum(len(row['modules']) for row in selected) and
            {a['name'] for a in manifest['artifacts']} == expected, 'Incomplete or duplicate release')
    require({a['name'] for a in manifest['artifacts']} == {n for n in listed if n.endswith('.jar')}, 'Release manifest differs from files')
    for a in manifest['artifacts']:
        require(digest(folder / a['name']) == a['sha256'], 'Manifest checksum mismatch')
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        builds = manifest.get('matrix_builds', [])
        require(len(builds) == len(manifest['entries']) and
                {b['entry']['id'] for b in builds} == {r['id'] for r in manifest['entries']},
                'Missing scoped full-matrix verification')
        for row in manifest['entries']:
            build = next(b for b in builds if b['entry']['id'] == row['id'])
            require(build['entry'] == row and len(build['artifacts']) == len(row['modules']) and
                    {a['name'] for a in build['artifacts']} == {filename(row, m) for m in row['modules']},
                    'Scoped matrix provenance mismatch')
            for item in build['artifacts']:
                require(item.get('module') in row['modules'] and item['name'] == filename(row, item['module']) and
                        isinstance(item.get('sha256'), str) and re.fullmatch(r'[0-9a-f]{64}', item['sha256']) and
                        ('size' not in item or (type(item['size']) is int and item['size'] > 0)),
                        'Invalid scoped matrix artifact metadata')
        for artifact in manifest['artifacts']:
            require(artifact.get('endpoint') in {r['id'] for r in selected}, 'Scoped artifact outside release scope')
            row = next(r for r in selected if r['id'] == artifact['endpoint'])
            build = next(b for b in builds if b['entry']['id'] == row['id'])
            require(artifact['branch'] == row['branch'] and artifact['sha'] == row['sha'] and
                    artifact['module'] in row['modules'] and
                    any(artifact == a | {'branch': row['branch'], 'sha': row['sha'], 'endpoint': row['id']}
                        for a in build['artifacts']), 'Scoped artifact provenance mismatch')
            verify_jar(folder / artifact['name'], row, artifact['module'])
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        require((folder / 'client-updates-standard.json').is_file(), 'Missing scoped standard updater catalog')
    for edition in ('standard', 'cf'):
        metadata = folder / f'client-updates-{edition}.json'
        if metadata.exists():
            import client_updates
            catalog_tag = manifest['tag'].removesuffix('-cf') if edition == 'cf' else manifest['tag']
            require(load_json(metadata) == client_updates.catalog(folder, catalog_tag, edition), 'Updater catalog differs from verified JARs')
    import companion_release
    companion_release.verify_release(folder, manifest)
    return manifest


def publish(folder):
    manifest = verify_bundle(folder)
    validate_matrix(manifest['entries'])
    require(all(row.get('distribution', 'standard') == 'standard' for row in manifest['entries']),
            'CF workflow builds are review artifacts only')
    repo, tag = os.environ['GITHUB_REPOSITORY'], os.environ['RELEASE_TAG']
    require(manifest['repository'] == repo and manifest['publish'] is True and tag == manifest['tag'], 'Release authorization mismatch')
    require(tag.startswith('v') and VERSION.fullmatch(tag[1:]), 'Invalid release tag')
    version_rows = release_rows(manifest) if manifest.get('release_scope') == HOTFIX_SCOPE else manifest['entries']
    require(all(row['version'] == tag[1:] for row in version_rows), 'Mixed release versions')
    target = release_target(manifest)
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        require(os.environ.get('GITHUB_EVENT_NAME') == 'workflow_dispatch' and
                os.environ.get('GITHUB_REF') == 'refs/heads/' + DEFAULT_BRANCH and
                os.environ.get('GITHUB_SHA') == manifest['controller'] and
                run('git', 'rev-parse', 'HEAD') == manifest['controller'], 'Scoped publication controller provenance mismatch')
    require(str(manifest['run_id']) == os.environ['GITHUB_RUN_ID'], 'Release belongs to another workflow run')
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        verify_modernui_releases(manifest)
    matching_tags = api(repo, 'git/matching-refs/tags/' + quote(tag, safe=''))
    if any(item['ref'] == 'refs/tags/' + tag for item in matching_tags):
        require(api(repo, 'commits/' + quote(tag, safe=''))['sha'] == target, 'Existing tag points to a different commit')
    else:
        # Draft releases do not guarantee that a missing tag is materialized yet.
        # Create the exact frozen tag first; a racing existing ref makes this fail closed.
        subprocess.run(['gh', 'api', '--method', 'POST', f'repos/{repo}/git/refs',
                        '-f', 'ref=refs/tags/' + tag, '-f', 'sha=' + target], check=True)
    # gh refuses existing releases; never overwrite an earlier release or its assets.
    command = ['gh', 'release', 'create', tag, '--repo', repo, '--target', target, '--draft',
               '--verify-tag', '--title', f'MusicHud TuneWeave {tag[1:]}', '--notes-file', str(folder / 'RELEASE_NOTES.md')]
    # A scoped draft must retain the full release as the automatic download entry point.
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        command += ['--latest=false']
    prerelease = '-' in tag
    if prerelease:
        command += ['--prerelease']
    subprocess.run(command, check=True)
    # An existing tag must resolve to the same default-branch source commit.
    require(api(repo, 'commits/' + quote(tag, safe=''))['sha'] == target, 'Existing tag points to a different commit')
    subprocess.run(['gh', 'release', 'upload', tag, '--repo', repo,
                    *[str(p) for p in sorted(folder.iterdir())]], check=True)
    if manifest.get('release_scope') == HOTFIX_SCOPE:
        print('Scoped release uploaded as draft; awaiting runtime acceptance before publication.')
    else:
        subprocess.run(['gh', 'release', 'edit', tag, '--repo', repo, '--draft=false',
                        '--latest=false' if prerelease else '--latest'], check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['plan', 'build', 'bundle', 'publish'])
    parser.add_argument('--source', type=Path)
    parser.add_argument('--input', type=Path)
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    if args.command == 'plan': plan()
    elif args.command == 'build': build(args.source, args.output)
    elif args.command == 'bundle': bundle(args.input, args.output)
    else: publish(args.input)
