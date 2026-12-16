"""Generate both comparison charts with Python 3.10+. Run from any directory."""
import json
from pathlib import Path
from html import escape

HERE = Path(__file__).resolve().parent
CASES = ('browse', 'book', 'contention', 'race')
BASE = '9358af1'
INK, GRAY, LINE = '#102e40', '#425d72', '#d4e0e6'
OLD, UP, DOWN = '#69829a', '#006951', '#9c3e14'


def chart(folder, version, vi=True):
    rows = json.loads((folder / 'pair.json').read_text(encoding='utf-8'))['rows']
    data = {(r['build'], r['scenario'], r['mode']): r for r in rows}
    assert len(rows) == len(data) == 24
    builds = (BASE, version)
    only = version == '44d86f1'
    color = '#007e75' if only else '#594ab2'

    def l(en, vn):
        return vn if vi else en

    def n(value, digits=2):
        label = f'{value:.{digits}f}'
        return label.replace('.', ',') if vi else label

    def pair(case, mode, field):
        return [data[v, case, mode][field] for v in builds]

    def link(case, mode, field, digits=0):
        return ' → '.join(n(v, digits) for v in pair(case, mode, field))

    label = l('A only', 'Chỉ phần A') if only else l('Integrated A+B+C', 'Tích hợp A+B+C')
    title = l('Phase 1 vs ' + label, 'Phase 1 so với ' + ('phần A độc lập' if only else 'bản tích hợp A+B+C'))
    subtitle = l('Two HTTP requests per booking in both builds.', 'Cả hai bản dùng 2 yêu cầu HTTP cho mỗi đơn.') if only else l(
        'Booking uses 2 then 4 requests. Rate limits and hold quotas are off.',
        'Đặt vé tăng từ 2 lên 4 yêu cầu HTTP. Đã tắt giới hạn yêu cầu và hạn mức giữ ghế.')
    a = ['<svg xmlns="http://www.w3.org/2000/svg" width="1440" height="840" viewBox="0 0 1440 840" role="img" aria-labelledby="title desc">',
         f'<title id="title">{title}</title>',
         '<desc id="desc">' + l('Each pair compares its own baseline with the second build. Exact figures are in the report.',
             'Mỗi cặp thanh so với bản gốc trong cùng phiên. Số liệu đầy đủ ở các bảng bên dưới.') + '</desc>',
         '<style>text{font-family:"Segoe UI",Arial,sans-serif;font-variant-numeric:tabular-nums}</style>']

    def rect(x, y, w, h, fill, radius=0):
        if w > 0:
            a.append(f'<rect x="{x}" y="{y}" width="{w:.2f}" height="{h}" fill="{fill}" rx="{radius}"/>')

    def text(x, y, content, size=21, fill=INK, weight=400, anchor='start'):
        a.append(f'<text x="{x}" y="{y}" font-size="{size}" text-anchor="{anchor}" font-weight="{weight}" fill="{fill}">{escape(str(content))}</text>')

    rect(0, 0, 1440, 840, '#ffffff')
    rect(0, 0, 1440, 7, color)
    text(36, 45, 'CINEMA BOOKING API    /    KAGGLE CPU    /    K6', 17, GRAY, 650)
    text(36, 93, title, 39, INK, 720)
    text(36, 128, subtitle, 21, GRAY)
    for i, (key, name, col) in enumerate(zip(builds, ['Phase 1', label], [OLD, color])):
        rect(1040, 39 + i*39, 34, 13, col, 3)
        text(1088, 53 + i*39, name, 20, INK, 600)
        text(1404, 53 + i*39, key, 19, GRAY, 400, 'end')
    rect(28, 153, 1384, 83, '#edf3f7', 8)
    heads = [
        (46, l('Scenario','Kịch bản'), l('k6 workflow','Luồng k6')),
        (248, l('Throughput ↑','Thông lượng ↑'), l('Workflows/s · 12 VUs','Luồng/giây · 12 VU')),
        (570, 'P95 HTTP ↓', l('ms · target 100/s','ms · mục tiêu 100/s')),
        (889, l('SQL/workflow ↓','SQL/luồng ↓'), l('Calls · target 100/s','Lệnh · mục tiêu 100/s')),
        (1210, l('HTTP errors','Lỗi HTTP'), l('Target 100/s','Mục tiêu 100/s'))]
    for x, name, unit in heads:
        text(x, 188, name, 23, INK, 700)
        text(x, 218, unit, 18, GRAY)
    descriptions = l(['Seat maps','Paid bookings','Hold seats','Hold and release'],
                     ['Xem sơ đồ ghế','Đặt và thanh toán','Tranh giữ ghế','Giữ rồi nhả ghế'])
    for i, case in enumerate(CASES):
        y = 236 + 113*i
        if i % 2:
            rect(28, y, 1384, 113, '#f7fafb')
        text(46, y+52, case, 25, INK, 700)
        text(46, y+81, descriptions[i], 18, GRAY)
        for x in (225, 546, 865, 1188):
            rect(x, y+12, 1, 89, LINE)
        for x, mode, key in ((248,'closed','throughput'), (570,'fixed','http_p95_ms'), (889,'fixed','sql_per_it')):
            values = pair(case,mode,key)
            change = (values[1] / values[0] - 1)*100
            better = change > 0 if key=='throughput' else change < 0
            delta = ('+' if change>0 else '−') + n(abs(change),1)+'%'
            if abs(change)<.05:
                delta = '≈ 0%'
            for j, v in enumerate(values):
                yy = y+29+j*37
                rect(x, yy-8, 168, 16, '#e7eef2', 3)
                rect(x, yy-8, 168*v/max(values), 16, (OLD, color)[j], 3)
                text(x+180, yy+7, n(v), 22, (GRAY, INK)[j], 600)
            text(x+282, y+103, delta, 18, GRAY if abs(change)<.05 else (UP if better else DOWN), 650, 'end')
        for j, value in enumerate(pair(case,'fixed','http_error')):
            rect(1210,y+22+j*37,14,14,(OLD,color)[j],3)
            text(1237,y+36+j*37, ('0' if value==0 else n(value*100,3))+'%',22,(GRAY,INK)[j],600)
    rect(28,688,1384,1,LINE)
    text(41,719,l('Bars start at zero and scale within each pair. Percentages use the Phase 1 run in this notebook.',
                  'Mỗi cặp thanh có thang riêng từ 0. Phần trăm thay đổi tính theo Phase 1 trong cùng phiên.'),19,GRAY)
    rect(28,740,1384,81,'#e9f4f3' if only else '#f0eef9',7)
    text(45,771,l('book  /  Dropped starts at 100/s','book  /  Lượt bỏ khi đặt mục tiêu 100/s'),19,GRAY,600)
    text(45,805,link('book','fixed','dropped'),26,INK,700)
    text(562,771,l('race  /  Successful holds at 100/s','race  /  Lượt giữ thành công ở mục tiêu 100/s'),19,GRAY,600)
    text(562,805,link('race','fixed','created'),26,INK,700)
    text(1100,771,l('Double bookings','Ghế bị đặt trùng'),19,GRAY,600)
    audit = json.loads((folder/'pair.json').read_bytes())['environment']
    text(1100,805,' → '.join(str(audit[v]['audit'][2]) for v in builds),26,INK,700)
    a.append('</svg>')
    name = 'comparison.vi.svg' if vi else 'comparison.svg'
    (folder/name).write_text('\n'.join(a)+'\n',encoding='utf-8',newline='\n')


if __name__ == '__main__':
    for subdir, version in [('a-only','44d86f1'),('pair','1abd201')]:
        for vi in (True, False):
            chart(HERE/subdir, version, vi)
