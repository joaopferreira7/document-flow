"""Escreve nota.html (frente) e verso.html: as duas faces do papel da abertura.

Os valores vêm de samples/nota.xml. As barras são só desenho: não codificam nada.
"""
import random
from pathlib import Path

HERE = Path(__file__).parent
CSS = """
@font-face{font-family:Geist;src:url(../assets/fonts/geist-latin-wght-normal.woff2);font-weight:100 900}
@font-face{font-family:'Geist Mono';src:url(../assets/fonts/geist-mono-latin-wght-normal.woff2);font-weight:100 900}
*{box-sizing:border-box;margin:0}
body{position:relative;width:1000px;height:1414px;overflow:hidden;background:#fbfcfe;color:#10182b;font-family:Geist}
.pg{position:absolute;inset:54px 50px}
.row{display:flex;border:2px solid #10182b;border-bottom:0}
.row.end{border-bottom:2px solid #10182b}
.row>div{flex:1;padding:9px 14px 11px;border-left:2px solid #10182b;min-width:0}
.row>div:first-child{border-left:0}
small{display:block;font-size:13px;font-weight:500;letter-spacing:.02em;color:#4a5469;white-space:nowrap}
b{display:block;margin-top:3px;font-size:22px;font-weight:600;letter-spacing:-.01em;white-space:nowrap}
h2{margin:24px 0 8px;font-size:15px;font-weight:700;letter-spacing:.04em}
.num{text-align:right}
#total{font-weight:700;font-size:34px;line-height:1.06;letter-spacing:-.045em}
table{width:100%;border-collapse:collapse;border:2px solid #10182b}
th,td{padding:12px 14px;text-align:right;font-size:20px;font-weight:500;border-top:1px solid #9aa3b5;white-space:nowrap}
th{font-size:13px;color:#4a5469;border-top:0;padding:8px 14px}
th:first-child,td:first-child{text-align:left}
"""
random.seed(1042)
x, bars = 0, []
while x < 380:
    w = random.choice((2, 2, 4, 6))
    bars.append(f'<rect x="{x}" width="{w}" height="62"/>')
    x += w + random.choice((2, 2, 4))


def cell(label, value, flex=1, num=False, id_=""):
    attr = f' id="{id_}"' if id_ else ""
    return f'<div style="flex:{flex}"{" class=num" if num else ""}><small>{label}</small><b{attr}>{value}</b></div>'


def row(*cells, end=False):
    return f'<div class="row{" end" if end else ""}">{"".join(cells)}</div>'


items = [
    ("Parafuso sextavado M8 x 40 mm", "1.000", "0,35", "350,00"),
    ("Luva de proteção nitrílica tamanho G", "50", "12,90", "645,00"),
    ("Catálogo de produtos (brinde)", "1", "5,00", "5,00"),
]
front = f"""<div class="pg">
<div class="row"><div style="flex:1.25;padding:20px 18px"><b style="font-size:25px;font-weight:700">Fornecedor Exemplo Ltda</b>
<p style="margin-top:8px;font-size:18px;line-height:1.4">Rua de Exemplo, 100, Centro<br>São Paulo, SP, 01001-000</p></div>
<div style="flex:.62;text-align:center;padding-top:16px"><b style="font-size:33px;font-weight:700;letter-spacing:.02em">DANFE</b><p style="font-size:14px;line-height:1.3;margin-top:4px">Documento auxiliar da<br>nota fiscal eletrônica</p><b style="margin-top:12px">Nº 1042</b><p style="font-size:15px">Série 1</p></div>
<div style="flex:1.2;padding:22px 16px 10px"><svg viewBox="0 0 380 62" width="100%" height="84" preserveAspectRatio="none" fill="#10182b">{''.join(bars)}</svg><b style="margin-top:14px;text-align:center;font-size:20px;font-weight:700">SEM VALOR FISCAL</b></div></div>
{row(cell("NATUREZA DA OPERAÇÃO", "Venda de mercadoria", 1.4), cell("CNPJ", "12.345.678/0001-95"), end=True)}
<h2>DESTINATÁRIO</h2>
{row(cell("NOME", "Empresa Exemplo Ltda", 1.5), cell("CNPJ", "12.ABC.345/01DE-35", 1.1), cell("EMISSÃO", "10/09/2026", .7))}
{row(cell("ENDEREÇO", "Rua de Exemplo, 100", 1.5), cell("MUNICÍPIO", "São Paulo", 1.1), cell("UF", "SP", .7), end=True)}
<h2>FATURA</h2>
{row(cell("PARCELA 001, VENCE 10/10/2026", "R$ 500,00"), cell("PARCELA 002, VENCE 10/11/2026", "R$ 500,00"), end=True)}
<h2>CÁLCULO DO IMPOSTO</h2>
{row(cell("VALOR DOS PRODUTOS", "995,00", 1, True), cell("FRETE", "30,00", 1, True), cell("DESCONTO", "25,00", 1, True), cell("SEGURO", "0,00", 1, True))}
{row(cell("BASE DO ICMS", "0,00", 1, True), cell("VALOR DO ICMS", "0,00", 1, True), cell("VALOR TOTAL DA NOTA", "R$&nbsp;1.000,00", 1.34, True, "total"), end=True)}
<h2>PRODUTOS</h2>
<table><tr><th>DESCRIÇÃO</th><th>QTD.</th><th>UNITÁRIO</th><th>TOTAL</th></tr>{''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in i) + '</tr>' for i in items)}</table>
<h2>DADOS ADICIONAIS</h2>
<div class="row end"><div style="height:235px;font-size:19px;line-height:1.5;padding-top:14px">Pedido PC-2026-0042<br>Documento sem valor fiscal, gerado para teste.<br>O catálogo é brinde e não entra no total.</div></div>
</div>"""
back = """<svg viewBox="0 0 32 32" style="position:absolute;left:330px;top:500px;width:340px"><rect width="32" height="32" rx="8" fill="#12295E"/><path d="M8 11h11M8 16h16M8 21h16" fill="none" stroke="#6CCBFF" stroke-width="2.4" stroke-linecap="round"/><circle cx="23.5" cy="11" r="2.4" fill="#FFB13D"/></svg>
<p style="position:absolute;top:880px;width:1000px;text-align:center;font-weight:600;font-size:84px;letter-spacing:-.04em">DocumentFlow</p>"""
for name, body in (("nota", front), ("verso", back)):
    (HERE / f"{name}.html").write_text(f'<!doctype html><html lang="pt-BR"><meta charset="utf-8"><style>{CSS}</style><body>{body}</body></html>', "utf-8", newline="\n")
