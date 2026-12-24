"""Fetch the pinned Robolectric runtime and JUnit dependencies once per checkout."""
import concurrent.futures, hashlib, pathlib, subprocess, zipfile
root = pathlib.Path(__file__).resolve().parent
def fetch(item):
    checksum, name, url = item.split()
    path = root / name
    path.parent.mkdir(exist_ok=True)
    if not path.is_file():
        temp = path.with_suffix('.part')
        print("Fetching",name,flush=True)
        subprocess.run(['curl', '-fsSL', '--retry', '2', '--retry-max-time', '90',
                        '--connect-timeout', '15',
                        '--speed-time', '25', '--speed-limit', '1024', '--max-time', '360',
                        url, '-o', str(temp)], check=True, timeout=465)
    else:
        temp = path
    h = hashlib.sha256()
    with temp.open('rb') as src:
        for buf in iter(lambda: src.read(1 << 20), b''):
            h.update(buf)
    if h.hexdigest() != checksum:
        raise ValueError(f'Unexpected digest: {path}. Check your download and retry.')
    if temp != path:
        temp.replace(path)
    if path.suffix == '.aar':
        with zipfile.ZipFile(path) as archive:
            path.with_suffix('.jar').write_bytes(archive.read('classes.jar'))
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
    list(pool.map(fetch, (root / 'dependencies.lock').read_text().splitlines()))
print('Robolectric test dependencies verified.')
