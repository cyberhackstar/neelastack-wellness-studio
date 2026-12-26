"""Reconcile operator subscriptions independently of each studio's student ledger."""
import base64
import datetime as dt
import json
import os
import re
import urllib.request
from zoneinfo import ZoneInfo
from console import check, save
from operations import locked, read, event


class Provider:
    def __init__(self):
        key=os.environ['SAAS_KEY_ID']
        self.mode=os.environ['SAAS_MODE']
        check(self.mode in ('test','live') and key.startswith('rzp_'+self.mode+'_'))
        secret=os.environ['SAAS_KEY_SECRET']
        check(secret)
        self.auth='Basic '+base64.b64encode((key+':'+secret).encode()).decode()

    def request(self,path,payload=None):
        req=urllib.request.Request('https://api.razorpay.com/v1/'+path,
            data=None if payload is None else json.dumps(payload).encode(),
            headers={'Authorization':self.auth,'Content-Type':'application/json'})
        with urllib.request.urlopen(req,timeout=10) as res:
            return json.load(res)


def valid_id(value,prefix):
    check(isinstance(value,str) and re.fullmatch(prefix+'_[a-zA-Z0-9]+',value))
    return value


def india(timestamp):
    check(type(timestamp) is int and timestamp>0)
    return str(dt.datetime.fromtimestamp(timestamp,ZoneInfo('Asia/Kolkata')).date())


def record(registry,slug,bill,invoice,payment):
    amount=bill['fee']*100
    check(payment['id']==invoice['payment_id'] and payment['status']=='captured' and payment['captured'] is True)
    check(payment['currency']==invoice['currency']=='INR' and payment['amount']==invoice['amount']==invoice['amount_paid']==amount)
    check(invoice['amount_due']==0 and payment['amount_refunded']==0)
    check((invoice.get('order_id') and payment.get('order_id')==invoice['order_id']) or
          (invoice.get('id') and payment.get('invoice_id')==invoice['id']))
    check(0<invoice['billing_end']-invoice['billing_start']<=32*86400)
    until=india(invoice['billing_end']-1)
    reference='Razorpay/'+payment['id']
    date=india(invoice['paid_at'])
    with locked(registry):
        row=registry.records()[slug]
        current=read(registry.root/'services.json')[slug]['billing']
        check(current['id']==bill['id'] and current['mode']==bill['mode'])
        if bill['mode']!='live':
            return
        items=registry.ledger()
        previous=next((i for i in items if i['reference']==reference),None)
        if previous:
            check(previous['slug']==slug and previous.get('subscription')==bill['id'])
        else:
            items.append(dict(slug=slug,date=date,reference=reference,amount=bill['fee'],subscription=bill['id']))
            save(registry.book,items)
        # Replaying after a crash between the two writes repairs access without a second receipt.
        if until>row['until']:
            registry.change('/studios',dict(row,plan=bill['plan'],fee=bill['fee'],until=until))
            event(registry,slug,'Payment confirmed. Access through '+until)


def reconcile(registry,slug,provider):
    check(registry.stage!='uat' or provider.mode=='test','UAT requires test billing')
    file=registry.root/'services.json'
    with locked(registry):
        services=read(file)
        bill=services[slug]['billing']
        if bill['state']=='creating':
            raise ValueError('Provider review required')
        if bill['state']=='queued':
            row=registry.records()[slug]
            check(not row['suspended'])
            plan=provider.request('plans/'+valid_id(bill['planId'],'plan'))
            check(plan['id']==bill['planId'] and plan['period']=='monthly' and plan['interval']==1)
            check(plan['item']['currency']=='INR' and plan['item']['amount']==bill['fee']*100)
            # Never issue a second mandate after an ambiguous creation response.
            bill.update(state='creating',mode=provider.mode)
            save(file,services)
            sub=provider.request('subscriptions',dict(plan_id=bill['planId'],total_count=12,quantity=1,
                                 customer_notify=0,notes={'studio':slug}))
            link=sub['short_url']
            check(re.fullmatch(r'https://(?:rzp\.io|rzp\.to|razorpay\.com)/[a-zA-Z0-9_/.-]+',link))
            bill.update(id=valid_id(sub['id'],'sub'),url=link,state='created')
            save(file,services)
            event(registry,slug,'Subscription link created in '+provider.mode+' mode')
            return
        check(bill['mode']==provider.mode)
        sub_id=valid_id(bill['id'],'sub')
    sub=provider.request('subscriptions/'+sub_id)
    check(sub['id']==sub_id and sub['plan_id']==bill['planId'] and sub['notes']['studio']==slug)
    entries=provider.request('invoices?subscription_id='+sub_id+'&count=100')['items']
    check(len(entries)<100)
    review=False
    for invoice in entries:
        if invoice['status']!='paid':continue
        try:
            check(invoice.get('subscription_id',sub_id)==sub_id)
            payment=provider.request('payments/'+valid_id(invoice['payment_id'],'pay'))
            record(registry,slug,bill,invoice,payment)
        except (KeyError,TypeError,ValueError):
            review=True
    with locked(registry):
        services=read(file)
        current=services[slug]['billing']
        check(current.get('id')==sub_id)
        current.update(state=sub['status'],review=review)
        if sub['status']!='created':current.pop('url',None)
        save(file,services)
    check(not review,'Invoice requires review')
