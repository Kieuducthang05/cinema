"""Read-only verification of the finalized local F5 handoff, after all timed load."""
import hashlib,json,re,xml.etree.ElementTree as ET,zipfile
from pathlib import Path
from urllib.parse import unquote

repo=Path(__file__).resolve().parents[2];root=repo/'target/a4-f5'
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
def sha(path):
    value=hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda:stream.read(1024*1024),b''):value.update(block)
    return value.hexdigest()
manifest=read(root/'manifest.json')
for item in manifest['files']:
    path=(repo/item['path']).resolve()
    assert path.is_relative_to(repo),item['path']
    assert path.is_file() and path.stat().st_size==item['bytes'],item['path']
    assert sha(path)==item['sha256'],item['path']
build=read(root/'after-build.json')
assert build['verifyFresh'] and build['uncommitted']
assert sha(root/'after.jar')==build['jarSha256']
actual={str(p.relative_to(repo)).replace('\\','/'):sha(p) for p in (repo/'src/main').rglob('*') if p.is_file()}
assert actual==build['sources'],'Current main source differs from the measured build'
archived={str(p.relative_to(root/'after-src')).replace('\\','/'):sha(p) for p in (root/'after-src').rglob('*') if p.is_file()}
source={str(p.relative_to(repo/'src')).replace('\\','/'):sha(p) for p in (repo/'src').rglob('*') if p.is_file()}
assert source==archived,'Current source/tests differ from the verified archive'
with zipfile.ZipFile(root/'after.jar') as jar:
    poms=[n for n in jar.namelist() if n.startswith('META-INF/maven/') and n.endswith('/cinema/pom.xml')]
    assert len(poms)==1,poms
    assert jar.read(poms[0])==(repo/'pom.xml').read_bytes(),'POM differs from the one embedded in the JAR'
gate=[ET.parse(p).getroot() for p in (root/'after-gate').glob('TEST-*.xml')]
assert sum(int(x.get('tests','0')) for x in gate)==187
assert all(int(x.get(k,'0'))==0 for x in gate for k in ('failures','errors','skipped'))
docs=repo/'docs/phase-2/A-toi-uu-ghe/minh-chung'
report=read(docs/'2026-12-11-A4-F5-so-lieu.json')
assert report['technicalAcceptancePassed']
assert report['pure']==read(root/'full-f4-analysis.json')
assert report['current']==read(root/'full-after-retry-01-analysis.json')
assert all(p['allPerformanceCriteriaPassed'] and all(p['acceptance'].values()) for p in (report['pure'],report['current']))
assert report['ownerAcceptance']=='Chưa có xác nhận mới của chủ việc A1/A4'
assert report['interruption']['reusePartialRun'] is False
doc_files=[p for p in docs.glob('2026-12-11-A4-F5-*.md')]
doc_files += [repo/p for p in ('docs/phase-2/04-theo-doi-nghiem-thu.md','docs/phase-2/06-bien-ban-ban-giao.md',
    'docs/phase-2/A-toi-uu-ghe/README.md','docs/phase-2/A-toi-uu-ghe/ke-hoach.md',
    'docs/phase-2/A-toi-uu-ghe/bao-cao-thuc-hien.md','docs/phase-2/A-toi-uu-ghe/minh-chung/README.md',
    'docs/phase-2/A-toi-uu-ghe/minh-chung/2026-12-02-A4-bien-ban.md','loadtest/f5/README.vi.md')]
for path in doc_files:
    for link in re.findall(r'\]\(([^)]+)\)',path.read_text(encoding='utf-8')):
        if re.match(r'^[a-zA-Z]+:',link) or link.startswith('#'):continue
        target=unquote(link.split('#')[0])
        assert (path.parent/target).resolve().exists(),f'{path.relative_to(repo)} -> {link}'
tracker=(repo/'docs/phase-2/04-theo-doi-nghiem-thu.md').read_text(encoding='utf-8')
for code in ('A1','A4'):
    row=next(s for s in tracker.splitlines() if s.startswith('| '+code+' |'))
    assert '| Chờ nghiệm thu |' in row,(code,row)
print(json.dumps({'handoffConsistent':True,'manifestFiles':len(manifest['files']),
    'manifestBytes':sum(x['bytes'] for x in manifest['files']),'sourceFilesMatched':len(source),
    'testsPassed':187,'technicalAcceptancePassed':True,'ownerAcceptance':'pending'},ensure_ascii=False))
