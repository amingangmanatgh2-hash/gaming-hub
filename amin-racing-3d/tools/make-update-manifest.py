#!/usr/bin/env python3
"""Builds update-manifest.json for the in-app updater.

usage: make-update-manifest.py <dist dir> <release tag> <repo owner/name> <versionCode> <versionName> <minSdk>
Reads update/update-config.json (mandatory flag, notes, Myket channel, service URLs).
"""
import hashlib, json, os, sys, datetime

dist, tag, repo, code, name, min_sdk = sys.argv[1:7]
here = os.path.dirname(os.path.abspath(__file__))
cfg = json.load(open(os.path.join(here, '..', 'update', 'update-config.json'), encoding='utf-8'))

def asset(suffix):
    files = [f for f in os.listdir(dist) if f.endswith(suffix)]
    if len(files) != 1:
        sys.exit('expected exactly one *%s in %s, found %s' % (suffix, dist, files))
    f = files[0]
    p = os.path.join(dist, f)
    h = hashlib.sha256(open(p, 'rb').read()).hexdigest()
    return {'url': 'https://github.com/%s/releases/download/%s/%s' % (repo, tag, f), 'size': os.path.getsize(p), 'sha256': h}

gift = (cfg.get('services') or {}).get('giftApi', '').strip()
gift_file = os.path.join(here, '..', 'gift-api-url.txt')
if not gift and os.path.exists(gift_file):
    gift = open(gift_file).read().strip()
my = cfg.get('myket') or {}
m = {
    'schema': 1,
    'app': 'com.amin.racing3d',
    'versionCode': int(code),
    'versionName': name,
    'minSdk': int(min_sdk),
    'mandatory': bool(cfg.get('mandatory', False)),
    'minSupportedVersionCode': int(cfg.get('minSupportedVersionCode', 0)),
    'publishedAt': datetime.datetime.utcnow().replace(microsecond=0).isoformat() + 'Z',
    'releaseTag': tag,
    'notes': cfg.get('notes', {}),
    'apk': asset('-direct-release.apk'),
    'debugApk': asset('-direct-debug.apk'),
    'myket': {'versionCode': int(my.get('versionCode', 0)), 'mandatory': bool(my.get('mandatory', False)),
              'minSupportedVersionCode': int(my.get('minSupportedVersionCode', 0))},
    'services': {'giftApi': gift} if gift.startswith('https://') else {},
}
json.dump(m, open(os.path.join(dist, 'update-manifest.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print(json.dumps(m, ensure_ascii=False, indent=2))
