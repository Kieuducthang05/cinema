"""Generate editable draw.io charts and matching SVGs from the Kaggle results."""
import json
from html import escape
from pathlib import Path
from xml.etree import ElementTree as ET

HERE = Path(__file__).resolve().parent
CASES = ('browse', 'book', 'contention', 'race')
BASE = '9358af1'
INK, MUTED, LINE = '#1a1a1a', '#595959', '#b3b3b3'
BASE_FILL, BASE_STROKE = '#dae8fc', '#6c8ebf'
WIDTH, HEIGHT = 1440, 770


class Drawing:
    """Use the same geometry for SVG and native editable mxGraph cells."""

    def __init__(self, title):
        self.title = title
        self.svg = []
        self.file = ET.Element('mxfile', host='app.diagrams.net', type='device')
        diagram = ET.SubElement(self.file, 'diagram', name=title, id='comparison')
        model = ET.SubElement(diagram, 'mxGraphModel', grid='1', gridSize='10',
                              page='1', pageScale='1', pageWidth=str(WIDTH),
                              pageHeight=str(HEIGHT), math='0', shadow='0')
        self.root = ET.SubElement(model, 'root')
        ET.SubElement(self.root, 'mxCell', id='0')
        ET.SubElement(self.root, 'mxCell', id='1', parent='0')

    def cell(self, value, style, x, y, width, height):
        cell = ET.SubElement(self.root, 'mxCell', id=str(len(self.root)),
                             value=str(value), style=style, vertex='1', parent='1')
        ET.SubElement(cell, 'mxGeometry', x=str(x), y=str(y), width=str(width),
                      height=str(height), **{'as': 'geometry'})

    def rect(self, x, y, width, height, fill, stroke='none'):
        if width <= 0:
            return
        self.svg.append(f'<rect x="{x}" y="{y}" width="{width:.3f}" '
                        f'height="{height}" fill="{fill}" stroke="{stroke}"/>')
        self.cell('', f'rounded=0;whiteSpace=wrap;html=0;fillColor={fill};'
                  f'strokeColor={stroke};strokeWidth=1;', x, y, width, height)

    def text(self, x, y, value, size=20, fill=INK, bold=False, anchor='start', width=320):
        self.svg.append(f'<text x="{x}" y="{y}" font-size="{size}" '
                        f'fill="{fill}" font-weight="{700 if bold else 400}" '
                        f'text-anchor="{anchor}">{escape(str(value))}</text>')
        align = 'right' if anchor == 'end' else 'left'
        left = x - width if anchor == 'end' else x
        self.cell(value, 'text;html=0;strokeColor=none;fillColor=none;'
                  f'align={align};verticalAlign=middle;whiteSpace=wrap;'
                  f'fontFamily=Arial;fontSize={size};fontColor={fill};'
                  f'fontStyle={1 if bold else 0};spacing=0;',
                  left, y - size, width, size * 1.3)

    def save(self, folder, stem):
        xml = ET.tostring(self.file, encoding='unicode')
        (folder / (stem + '.drawio')).write_text(xml + '\n', encoding='utf-8')
        svg = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{WIDTH}" '
               f'height="{HEIGHT}" viewBox="0 0 {WIDTH} {HEIGHT}" role="img" '
               f'aria-labelledby="title" content="{escape(xml, quote=True)}">\n'
               f'<title id="title">{escape(self.title)}</title>\n'
               '<style>text{font-family:Arial,sans-serif;'
               'font-variant-numeric:tabular-nums}</style>\n')
        (folder / (stem + '.svg')).write_text(svg + '\n'.join(self.svg) +
                                             '\n</svg>\n', encoding='utf-8')


def chart(folder, version, vi=True):
    results = json.loads((folder / 'pair.json').read_text(encoding='utf-8'))
    rows = results['rows']
    data = {(r['build'], r['scenario'], r['mode']): r for r in rows}
    assert len(rows) == len(data) == 24
    builds = (BASE, version)
    only = version == '44d86f1'
    fill, stroke = ('#d5e8d4', '#82b366') if only else ('#e1d5e7', '#9673a6')

    def l(en, vn):
        return vn if vi else en

    def n(value, digits=2):
        value = f'{value:.{digits}f}'
        return value.replace('.', ',') if vi else value

    def pair(case, mode, field):
        return [data[build, case, mode][field] for build in builds]

    def link(case, mode, field):
        return ' → '.join(n(value, 0) for value in pair(case, mode, field))

    label = l('A only', 'Phần A độc lập') if only else l('Integrated A+B+C', 'Tích hợp A+B+C')
    title = l('Phase 1 vs ', 'Phase 1 so với ') + label
    d = Drawing(title)
    d.rect(0, 0, WIDTH, HEIGHT, '#ffffff')
    d.text(30, 48, title, 32, bold=True, width=1300)
    for x, name, build, fc, sc in (
        (30, 'Phase 1', BASE, BASE_FILL, BASE_STROKE),
        (335, label, version, fill, stroke),
    ):
        d.rect(x, 81, 24, 18, fc, sc)
        d.text(x + 36, 98, name + ' · ' + build, 19, width=420)
    d.text(1410, 98, 'KAGGLE CPU · k6', 16, MUTED, anchor='end')

    columns = [30, 225, 546, 865, 1188, 1410]
    d.rect(30, 128, 1380, 72, '#f5f5f5', LINE)
    heads = [
        (46, l('Scenario', 'Kịch bản'), 'k6'),
        (244, l('Throughput ↑', 'Thông lượng ↑'), l('Workflows/s · 12 VUs', 'Luồng/giây · 12 VU')),
        (565, 'P95 HTTP ↓', l('ms · target 100/s', 'ms · mục tiêu 100/s')),
        (884, l('SQL/workflow ↓', 'SQL/luồng ↓'), l('Calls · target 100/s', 'Lệnh · mục tiêu 100/s')),
        (1206, l('HTTP errors', 'Lỗi HTTP'), l('Target 100/s', 'Mục tiêu 100/s')),
    ]
    for x, heading, unit in heads:
        d.text(x, 157, heading, 21, bold=True)
        d.text(x, 184, unit, 17, MUTED)

    descriptions = l(['Seat maps', 'Paid bookings', 'Hold seats', 'Hold and release'],
                     ['Xem sơ đồ ghế', 'Đặt và thanh toán', 'Tranh giữ ghế', 'Giữ rồi nhả ghế'])
    metrics = [(244, 'closed', 'throughput'), (565, 'fixed', 'http_p95_ms'),
               (884, 'fixed', 'sql_per_it')]
    maxima = {key: max(data[b, c, mode][key] for b in builds for c in CASES)
              for _, mode, key in metrics}
    for i, case in enumerate(CASES):
        y = 200 + 112 * i
        d.rect(30, y, 1380, 112, '#ffffff', LINE)
        d.text(46, y + 48, case, 23, bold=True, width=180)
        d.text(46, y + 77, descriptions[i], 17, MUTED, width=180)
        for x, mode, key in metrics:
            values = pair(case, mode, key)
            delta = (values[1] / values[0] - 1) * 100
            better = delta > 0 if key == 'throughput' else delta < 0
            for j, value in enumerate(values):
                yy = y + 23 + 33 * j
                d.rect(x, yy, 152, 16, '#f5f5f5')
                d.rect(x, yy, 152 * value / maxima[key], 16,
                       (BASE_FILL, fill)[j], (BASE_STROKE, stroke)[j])
                d.text(x + 166, yy + 16, n(value), 21, bold=bool(j), width=125)
            label_delta = ('+' if delta > 0 else '−') + n(abs(delta), 1) + '%'
            if abs(delta) < 0.05:
                label_delta = '≈ 0%'
            d.text(x + 281, y + 101, label_delta, 17,
                   '#38761d' if better else '#a61c00', True, 'end')
        for j, value in enumerate(pair(case, 'fixed', 'http_error')):
            d.rect(1206, y + 23 + 33 * j, 16, 16,
                   (BASE_FILL, fill)[j], (BASE_STROKE, stroke)[j])
            d.text(1234, y + 39 + 33 * j,
                   ('0' if value == 0 else n(value * 100, 3)) + '%',
                   21, bold=bool(j), width=150)
    for x in columns[1:-1]:
        d.rect(x, 128, 1, 520, LINE)

    audit = results['environment']
    footer = [
        (30, 500, l('book · Dropped starts at 100/s', 'book · Lượt bỏ ở mục tiêu 100/s'), link('book', 'fixed', 'dropped')),
        (545, 550, l('race · Successful holds at 100/s', 'race · Giữ thành công ở mục tiêu 100/s'), link('race', 'fixed', 'created')),
        (1110, 300, l('Double bookings', 'Ghế bị đặt trùng'), ' → '.join(str(audit[b]['audit'][2]) for b in builds)),
    ]
    for x, width, heading, value in footer:
        d.rect(x, 674, width, 72, '#f5f5f5', LINE)
        d.text(x + 15, 699, heading, 17, MUTED, width=width - 30)
        d.text(x + 15, 731, value, 25, bold=True, width=width - 30)
    d.save(folder, 'comparison.vi' if vi else 'comparison')


if __name__ == '__main__':
    for subdir, version in [('a-only', '44d86f1'), ('pair', '1abd201')]:
        for vi in (True, False):
            chart(HERE / subdir, version, vi)
