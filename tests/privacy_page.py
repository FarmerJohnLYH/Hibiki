"""Generate or verify the standalone, offline, script-free store policy."""
import html, pathlib, re, sys
root = pathlib.Path(__file__).resolve().parents[1]
policy = (root/'res/raw/privacy.txt').read_text(encoding='utf-8')
target = root/'docs/privacy.html'
body=[]
for i,line in enumerate(policy.splitlines()):
    if not line: continue
    tag='h1' if i==0 else 'h2' if re.match(r'^[一二三四五六七八九十]+、',line) else 'p'
    text=html.escape(line)
    text=re.sub(r'https://[A-Za-z0-9./_-]+',lambda m:f'<a href="{m[0]}" rel="noreferrer">{m[0]}</a>',text)
    body.append(f'<{tag}>{text}</{tag}>')
page="""<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer">
<meta http-equiv="Content-Security-Policy" content="default-src 'none';style-src 'unsafe-inline';base-uri 'none';form-action 'none'">
<title>离线视频字幕隐私政策</title>
<style>
body{font:1.06rem/1.85 system-ui,sans-serif;background:#fafcfb;color:#162e28;margin:0}
main{max-width:42rem;margin:auto;padding:2rem 6% 5rem;overflow-wrap:anywhere}
h1{font-size:1.7rem;line-height:1.35}h2{font-size:1.2rem;margin:2rem 0 .6rem;border-top:1px solid #ccded8;padding-top:1.3rem}
p{margin:.5rem 0}a,h2{color:#006454}
@media(prefers-color-scheme:dark){body{background:#10201d;color:#edf7f4}a,h2{color:#87e6d0}}
</style></head><body><main>
"""+'\n'.join(body)+'\n</main></body></html>\n'
if '--write' in sys.argv:
    target.write_text(page,encoding='utf-8')
assert target.read_text(encoding='utf-8')==page, 'Regenerate with python3 tests/privacy_page.py --write'
assert [html.unescape(re.sub(r'<[^>]+>','',x)) for x in body]==[x for x in policy.splitlines() if x]
print('Privacy text and page match')
