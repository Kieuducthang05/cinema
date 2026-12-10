import hashlib,json,sys
from datetime import datetime,timedelta
from pathlib import Path
repo=Path(sys.argv[1]); tools=repo/'target/a4-f2-tools'
source=repo/'loadtest/results/a1/2026-12-01T19-00-44-378Z/input-seed-snapshot.sql'
dest=tools/'input-f2-snapshot.sql'
assert not dest.exists(),'Do not overwrite the diagnostic fixture'
original=source.read_bytes(); text=original.decode(); lines=text.splitlines(keepends=True)
inside=False; count=0; minimum=None; maximum=None
for index,line in enumerate(lines):
    if line.startswith('COPY public.showtime ('):
        assert 'starts_at, ends_at' in line;inside=True;continue
    if inside and line.rstrip()=='\\.':inside=False;continue
    if not inside:continue
    fields=line.rstrip('\r\n').split('\t');assert len(fields)==9
    for col in (3,4):fields[col]=(datetime.fromisoformat(fields[col])+timedelta(days=1)).isoformat(sep=' ')
    start=datetime.fromisoformat(fields[3]);minimum=min(minimum or start,start);maximum=max(maximum or start,start)
    lines[index]='\t'.join(fields)+('\r\n' if line.endswith('\r\n') else '\n');count+=1
assert count==4500 and not inside
dest.write_bytes(''.join(lines).encode())
manifest=dict(originalSha256=hashlib.sha256(original).hexdigest(),diagnosticSha256=hashlib.sha256(dest.read_bytes()).hexdigest(),
              changedRows=count,changedFieldsPerRow=['starts_at','ends_at'],shiftHours=24,
              minimumStart=minimum.isoformat(),maximumStart=maximum.isoformat(),
              identityAndOtherDataUnchanged=True,purpose='Matched F2 controls/profiling only; not replacement acceptance baseline')
(tools/'fixture-transformation.json').write_text(json.dumps(manifest,indent=2))
print(json.dumps(manifest))
