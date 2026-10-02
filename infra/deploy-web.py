"""Publishes the waitlist page (web/) to Firebase Hosting, the same way `firebase deploy --only hosting` does.

Uses the Hosting REST API with a gcloud access token, so no Firebase CLI login is needed:
  python infra/deploy-web.py            (locally, signed in with gcloud)
CI runs it after google-github-actions/auth. Settings come from web/firebase.json.
"""
import gzip
import hashlib
import json
import os
import shutil
import subprocess
import sys
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB = os.path.join(ROOT, 'web')
PROJECT = os.environ.get('GCP_PROJECT', 'water-buddy-99490')
API = 'https://firebasehosting.googleapis.com/v1beta1'


GCLOUD = shutil.which('gcloud') or shutil.which('gcloud.cmd') or sys.exit('gcloud not found')


def gcloud(*args):
    return subprocess.run([GCLOUD, *args], capture_output=True, text=True, check=True).stdout.strip()


TOKEN = gcloud('auth', 'print-access-token')
# A person's gcloud login needs the project named for quota; a service account (CI) uses its own
# project, and isn't allowed to name one without an extra role.
PERSON = not gcloud('config', 'get-value', 'account').endswith('gserviceaccount.com')


def call(method, url, body=None, raw=None, content_type='application/json'):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    headers = {'Authorization': f'Bearer {TOKEN}', 'Content-Type': content_type}
    if PERSON:
        headers['x-goog-user-project'] = PROJECT
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req) as res:
            text = res.read().decode() or '{}'
            return json.loads(text) if text.strip().startswith('{') else {}
    except urllib.error.HTTPError as e:
        sys.exit(f'{method} {url} -> {e.code}: {e.read().decode()[:800]}')


def serving_config(hosting):
    """firebase.json's hosting section, in the API's shape."""
    config = {
        'cleanUrls': bool(hosting.get('cleanUrls')),
        'headers': [{'glob': h['source'], 'headers': {x['key']: x['value'] for x in h['headers']}} for h in hosting.get('headers', [])],
        'rewrites': [],
    }
    if hosting.get('trailingSlash') is False:
        config['trailingSlashBehavior'] = 'REMOVE'
    for r in hosting.get('rewrites', []):
        rule = {'glob': r['source']}
        if 'run' in r:
            rule['run'] = {'serviceId': r['run']['serviceId'], 'region': r['run'].get('region', 'us-central1')}
        elif 'destination' in r:
            rule['path'] = r['destination']
        config['rewrites'].append(rule)
    return config


def main():
    hosting = json.load(open(os.path.join(WEB, 'firebase.json'), encoding='utf-8'))['hosting']
    site = hosting['site']
    public = os.path.join(WEB, hosting['public'])

    # Every file, gzipped; Hosting identifies files by the SHA-256 of the gzipped bytes.
    files, blobs = {}, {}
    for folder, _, names in os.walk(public):
        for name in names:
            path = os.path.join(folder, name)
            web_path = '/' + os.path.relpath(path, public).replace(os.sep, '/')
            packed = gzip.compress(open(path, 'rb').read(), mtime=0)
            digest = hashlib.sha256(packed).hexdigest()
            files[web_path] = digest
            blobs[digest] = packed

    version = call('POST', f'{API}/sites/{site}/versions', {'config': serving_config(hosting)})['name']
    populated = call('POST', f'{API}/{version}:populateFiles', {'files': files})
    for digest in populated.get('uploadRequiredHashes', []):
        call('POST', f"{populated['uploadUrl']}/{digest}", raw=blobs[digest], content_type='application/octet-stream')
    call('PATCH', f'{API}/{version}?update_mask=status', {'status': 'FINALIZED'})
    call('POST', f'{API}/sites/{site}/releases?versionName={version}', {'message': os.environ.get('GITHUB_SHA', 'local deploy')[:40]})
    print(f'Published {len(files)} files to https://{site}.web.app')


main()
