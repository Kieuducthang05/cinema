"""Read-only SePay sandbox readiness/order probe. Never prints secrets or raw provider payloads."""
import argparse,base64,json,os,pathlib,re,urllib.request,urllib.error,ipaddress
from urllib.parse import urlparse,quote

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, response, code, message, headers, new_url):
        return None

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--invoice');parser.add_argument('--output',default='target/b-sandbox-readiness.json')
    args=parser.parse_args(); required=['SEPAY_MERCHANT_ID','SEPAY_SECRET_KEY','SEPAY_IPN_SECRET','PAYMENT_WEBHOOK_BASE_URL']
    missing=[key for key in required if not os.environ.get(key)]
    report={'environment':'sandbox','configured':{key:key not in missing for key in required},'status':'BLOCKED' if missing else 'CONFIG_READY',
        'missing':missing,'real_collection':'NOT_RUN','real_refund':'NOT_RUN'}
    webhook=os.environ.get('PAYMENT_WEBHOOK_BASE_URL','');host=urlparse(webhook).hostname
    private_host=host in ('localhost','127.0.0.1','::1') or bool(host and (host.endswith('.localhost') or host.endswith('.local')))
    try:
        if host: private_host=private_host or not ipaddress.ip_address(host).is_global
    except ValueError:
        pass
    if webhook and (urlparse(webhook).scheme!='https' or not host or private_host):
        report['status']='BLOCKED';report['webhook_issue']='Public HTTPS callback required for sandbox acceptance'
    if args.invoice and report['status']=='CONFIG_READY':
        if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}',args.invoice): raise SystemExit('Invalid invoice reference')
        credential=base64.b64encode((os.environ['SEPAY_MERCHANT_ID']+':'+os.environ['SEPAY_SECRET_KEY']).encode()).decode()
        request=urllib.request.Request('https://pgapi-sandbox.sepay.vn/v1/order/detail/'+quote(args.invoice,safe=''),headers={'Authorization':'Basic '+credential})
        try:
            with urllib.request.build_opener(NoRedirect()).open(request,timeout=15) as response: order=json.load(response)['data']
            report['order']={key:order.get(key) for key in ('order_invoice_number','order_status','order_amount','order_currency')}
            report['status']='ORDER_QUERY_PASS'
        except urllib.error.HTTPError as error:
            report['status']='ORDER_QUERY_FAILED';report['http_status']=error.code
        except Exception:
            report['status']='ORDER_QUERY_FAILED';report['reason']='Provider unreachable or invalid response; raw response omitted'
    path=pathlib.Path(args.output);path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(report,indent=2));return 2 if report['status']=='BLOCKED' else 1 if report['status']=='ORDER_QUERY_FAILED' else 0

if __name__=='__main__': raise SystemExit(main())
