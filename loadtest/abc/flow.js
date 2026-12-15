import http from 'k6/http';
import exec from 'k6/execution';
import crypto from 'k6/crypto';
import { SharedArray } from 'k6/data';
import { Counter, Trend } from 'k6/metrics';
import { check } from 'k6';
import { validBooking, classifyConflict } from '../k6/lib/conflicts.js';

const base = 'http://127.0.0.1:' + __ENV.PORT + '/api';
const tokens = new SharedArray('customers', () => JSON.parse(open(__ENV.TOKENS_FILE)));
const slots = new SharedArray('slots', () => JSON.parse(open(__ENV.SLOTS_FILE)));
const rate = Number(__ENV.RATE), duration = __ENV.SECONDS+'s', mode = __ENV.MODE;
const offset = Number(__ENV.OFFSET), customers = Number(__ENV.CUSTOMERS);
const vus = Math.max(100, rate) * Number(__ENV.VU_FACTOR || 1);
const metrics = {};
for (const name of ['map','conflict','hold','checkout','webhook','status','read','workflow']) {
    metrics[name] = new Trend('ms_'+name,true);
}
const counters = {};
for (const name of ['paid','conflicts','limited','unexpected','winning','server_errors']) {
    counters[name] = new Counter('abc_'+name);
}
export const options = {
    scenarios: {abc: {executor:'constant-arrival-rate', rate, timeUnit:'1s', duration,
        preAllocatedVUs:vus, maxVUs:vus, gracefulStop:'40s'}},
    thresholds: {'http_reqs{phase:load}':['count>=0'], 'http_req_failed{phase:load}':['rate>=0'],
        'http_req_duration{phase:load}':['max>=0']},
    summaryTrendStats:['med','p(95)','p(99)','max','avg'],
    systemTags:['name','status','expected_response','method','scenario','check']
};
function req(name,path,body,token,statuses,extra={}) {
    const headers = {'Content-Type':'application/json', ...extra};
    if (__ENV.ABC_TRACE === '1') headers['X-F2-Phase']='load';
    if (token) headers.Authorization='Bearer '+token;
    const r = http.request(body===null?'GET':'POST',base+path,body,
        {headers,tags:{name,phase:'load'},responseCallback:http.expectedStatuses(...statuses),timeout:'12s'});
    metrics[name].add(r.timings.duration);
    if (r.status>=500) counters.server_errors.add(1);
    return r;
}
function ok(res, label, validate) {
    let good = false;
    try { good=!!validate(res); } catch (_) {}
    if (!check(res,{[label]:()=>good})) {
        counters.unexpected.add(1);
        if (__ITER<2) console.error(label+' HTTP '+res.status);
    }
    return good;
}
export default function () {
    const i=exec.scenario.iterationInTest, t=Date.now();
    if (mode==='race' || (mode==='mixed' && i%10===9)) {
        const race=mode==='race';
        const [showtimeId,seat]=slots[0];
        const user=customers+(race?i:100+Math.floor(i/10)%300);
        const r=req('conflict','/bookings',JSON.stringify({showtimeId,seatIds:[seat]}),tokens[user],race?[201,409,429]:[409]);
        if (race && r.status===429) {
            if (ok(r,'rate limited',x=>x.json('code')==='RATE_LIMITED' && Number(x.headers['Retry-After'])>0)) counters.limited.add(1);
        } else if (race && r.status===201) {
            if (ok(r,'one winner',x=>validBooking(x,201,'PENDING',showtimeId,seat))) counters.winning.add(1);
        } else if (ok(r,'occupied seat',x=>classifyConflict(x,seat)==='seat')) counters.conflicts.add(1);
        return;
    }
    if (mode==='mixed' && i%5!==0) {
        const [id]=slots[1+(i%60)*120];
        const r=req('map','/showtimes/'+id+'/seats',null,null,[200]);
        ok(r,'120 seats',x=>x.status===200 && x.json().length===120);
        return;
    }
    const n=offset+(mode==='mixed'?Math.floor(i/5):i);
    const [showtimeId,seat]=slots[1+n], token=tokens[n%customers];
    const h=req('hold','/bookings',JSON.stringify({showtimeId,seatIds:[seat]}),token,[201]);
    if (!ok(h,'held',x=>validBooking(x,201,'PENDING',showtimeId,seat))) return;
    const id=h.json('id'), path='/bookings/'+id, price=h.json('totalPrice');
    const p=req('checkout',path+'/payment','',token,[201]);
    if (!ok(p,'new checkout',x=>x.status===201 && x.json('bookingId')===id && x.json('provider')==='fake'
        && x.json('amount')===price && x.json('paymentStatus')==='PENDING' && !!x.json('attemptId'))) return;
    const {attemptId,merchantReference,amount,currency}=p.json();
    const data=JSON.stringify({eventId:'abc-'+attemptId,providerTransactionId:'tx-'+attemptId,
        merchantReference,amount,currency,status:'SUCCEEDED'});
    const a=req('webhook','/payments/webhook/fake',data,null,[200],
        {'X-Fake-Signature':crypto.hmac('sha256',__ENV.FAKE_KEY,data,'hex')});
    if (!ok(a,'applied',x=>x.status===200 && x.json('outcome')==='APPLIED' && x.json('attemptId')===attemptId)) return;
    const s=req('status',path+'/payment',null,token,[200]);
    if (!ok(s,'succeeded',x=>x.status===200 && x.json('paymentStatus')==='SUCCEEDED'
        && x.json('bookingStatus')==='CONFIRMED' && x.json('attemptId')===attemptId)) return;
    const b=req('read',path,null,token,[200]);
    if (!ok(b,'correct booking',x=>validBooking(x,200,'CONFIRMED',showtimeId,seat,id))) return;
    counters.paid.add(1);
    metrics.workflow.add(Date.now()-t);
}
export function handleSummary(data) {
    data.load={rate,duration};
    return {[__ENV.RESULT_PATH]:JSON.stringify(data,null,2)};
}
