import hashlib,json,os,subprocess,sys,tempfile
from pathlib import Path
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as archive:
    assert archive.testzip() is None
    names=set()
    for line in archive.read('manifest.sha256').decode('utf-8-sig').splitlines():
        digest,name=line.split('  ',1)
        assert hashlib.sha256(archive.read(name)).hexdigest()==digest,name
        names.add(name)
    assert names=={n for n in archive.namelist() if not n.endswith('/')} - {'manifest.sha256'}
    with tempfile.TemporaryDirectory() as folder:
        archive.extractall(folder);task=Path(folder)
        for mode in ('focus','full'):
            run=subprocess.run([sys.executable,str(task/f'verification/{mode}-audit.py'),str(task/'replay-repo'),str(task/f'results/{mode}')],capture_output=True,text=True,env={**os.environ,'PYTHONDONTWRITEBYTECODE':'1'})
            if run.returncode:print(run.stdout);print(run.stderr)
            assert run.returncode==0,mode
            assert (task/f'results/{mode}/analysis.json').read_bytes()==archive.read(f'results/{mode}/analysis.json'),mode
        print(json.dumps(dict(zipCrcPassed=True,manifestFiles=len(names),bothReplayAuditsPassed=True,regeneratedAnalysisByteIdentical=True)))
