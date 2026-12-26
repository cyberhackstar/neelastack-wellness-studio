import datetime as dt
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch, Mock
from billing import reconcile
from console import Registry,today
from operations import perform
from signup import apply
from worker import run,notify


class OpsTest(unittest.TestCase):
    def setUp(self):
        temp=tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.home=Path(temp.name)
        self.reg=Registry(self.home/'registry')
        self.data=dict(slug='lotus',name='Lotus',email='maya@example.com',domain='lotus.example.com',
                       instructor='Maya',consent=True)
        env=patch.dict(os.environ,{'SAAS_PRO':'plan_Demo:2500','STUDIO_INBOX':''},clear=True)
        env.start()
        self.addCleanup(env.stop)
        self.inbox=self.reg.root/'inbox'
        proof=apply(self.inbox,self.data)
        self.approval=dict(token=proof['value'].split('=')[1],confirmed=True,port=4181)

    def approve(self):
        with patch('operations.verify',return_value=True):
            perform(self.reg,'/approve',self.approval)

    def service(self):
        return self.reg.snapshot()['services']['lotus']

    def test_dedicated_inbox_permissions(self):
        self.inbox.chmod(0o2770)
        proof=apply(self.inbox,self.data)
        token=proof['value'].split('=')[1]
        self.assertEqual(0o640,(self.inbox/(token+'.json')).stat().st_mode & 0o777)
        self.assertEqual(0o700,self.reg.root.stat().st_mode & 0o777)

    def test_signup_and_setup(self):
        for values in ({'consent':False},{'slug':'../db'},{'domain':'https://example.com/path'}):
            with self.assertRaises(ValueError):apply(self.inbox,dict(self.data,**values))
        with patch('operations.verify',return_value=False):
            with self.assertRaises(ValueError):perform(self.reg,'/approve',self.approval)
        self.assertEqual({},self.reg.records())
        self.approve()
        run(self.reg,self.home)
        self.assertEqual('ready',self.service()['provision'])
        self.assertEqual([],self.reg.snapshot()['applications'])
        env=self.home/'env/lotus.env'
        before=env.read_bytes()
        run(self.reg,self.home)
        self.assertEqual(before,env.read_bytes())
        self.assertEqual(0o600,env.stat().st_mode & 0o777)

    def test_reminders_and_backup_retry(self):
        self.approve()
        self.reg.change('/studios',dict(self.reg.records()['lotus'],until=str(today())))
        perform(self.reg,'/reminders',dict(slug='lotus',enabled=True))
        send=Mock(side_effect=TimeoutError)
        with self.assertRaises(TimeoutError):notify(self.reg,'lotus',send)
        notify(self.reg,'lotus',send)
        send.assert_called_once()
        perform(self.reg,'/monitor',dict(slug='lotus',enabled=True))
        with patch('worker.health'),patch('worker.backend_errors',return_value=0),patch('worker.subprocess.run',side_effect=[OSError(),None]) as command:
            run(self.reg,self.home)
            self.assertIn('Backup failed (OSError)',self.service()['issues'])
            run(self.reg,self.home)
            run(self.reg,self.home)
            self.assertEqual(2,command.call_count)
            self.assertEqual(str(today()),self.service()['lastBackup'])

    def test_launch_requires_explicit_scope_and_never_retries_uncertain_apply(self):
        self.approve()
        run(self.reg,self.home)
        perform(self.reg,'/launch',dict(slug='lotus',confirmed=True))
        with patch('worker.verify',return_value=True),patch('worker.subprocess.check_output',return_value=b''),patch('worker.subprocess.run',side_effect=[None,TimeoutError()]) as command:
            run(self.reg,self.home)
            command.assert_not_called()
            os.environ['SAAS_FIRST_DEPLOY']='lotus'
            run(self.reg,self.home)
            run(self.reg,self.home)
            self.assertEqual(command.call_count,2)
            self.assertEqual('deployment requires review',self.service()['provision'])

    def test_first_launch_with_approved_identity(self):
        self.approve()
        run(self.reg,self.home)
        perform(self.reg,'/launch',dict(slug='lotus',confirmed=True))
        os.environ['SAAS_FIRST_DEPLOY']='lotus'
        with patch('worker.verify',return_value=True) as verify,patch('worker.subprocess.check_output',return_value=b''),patch('worker.subprocess.run') as command,patch('worker.health') as health:
            run(self.reg,self.home)
            run(self.reg,self.home)
            verify.assert_called_once_with('lotus.example.com',self.approval['token'])
            health.assert_called_once()
            self.assertEqual(2,command.call_count)
            self.assertNotIn('--apply',command.call_args_list[0].args[0])
            self.assertEqual('--apply',command.call_args_list[1].args[0][-1])
            self.assertEqual('deployed',self.service()['provision'])

    def test_next_cycle_reconciles_once(self):
        client=self.mandate()
        reconcile(self.reg,'lotus',client)
        reconcile(self.reg,'lotus',client)
        first=self.reg.records()['lotus']
        second=dict(self.invoice,id='inv_B',order_id='order_B',payment_id='pay_B',
                    billing_start=self.start+30*86400,billing_end=self.start+60*86400)
        self.responses['payments/pay_B']=dict(self.payment,id='pay_B',order_id='order_B')
        self.responses['invoices?subscription_id=sub_A&count=100']['items']=[second,self.invoice]
        reconcile(self.reg,'lotus',client)
        reconcile(self.reg,'lotus',client)
        self.assertGreater(self.reg.records()['lotus']['until'],first['until'])
        self.assertEqual(2,len(self.reg.ledger()))
        self.assertEqual(2500,self.reg.snapshot()['monthly'])

    def test_mail_success_once(self):
        self.approve()
        self.reg.change('/studios',dict(self.reg.records()['lotus'],until=str(today())))
        perform(self.reg,'/reminders',dict(slug='lotus',enabled=True))
        send=Mock()
        notify(self.reg,'lotus',send)
        notify(self.reg,'lotus',send)
        send.assert_called_once()
        self.assertEqual(['sent'],list(self.service()['attempts'].values()))

    def mandate(self):
        self.approve()
        perform(self.reg,'/subscribe',dict(slug='lotus',plan='Pro'))
        with self.assertRaises(ValueError):perform(self.reg,'/subscribe',dict(slug='lotus',plan='Pro'))
        client=Mock(mode='live')
        self.start=int(dt.datetime.now().timestamp())
        self.invoice=dict(id='inv_A',order_id='order_A',amount=250000,currency='INR',amount_due=0,
                          amount_paid=250000,billing_start=self.start,billing_end=self.start+30*86400,
                          paid_at=self.start,status='paid',payment_id='pay_A')
        self.payment=dict(id='pay_A',status='captured',amount=250000,order_id='order_A',amount_refunded=0,
                          captured=True,currency='INR')
        self.responses={
            'plans/plan_Demo':dict(id='plan_Demo',period='monthly',interval=1,item=dict(currency='INR',amount=250000)),
            'subscriptions':dict(id='sub_A',short_url='https://rzp.io/i/mock'),
            'subscriptions/sub_A':dict(id='sub_A',plan_id='plan_Demo',notes={'studio':'lotus'},status='active'),
            'invoices?subscription_id=sub_A&count=100':dict(items=[self.invoice]),
            'payments/pay_A':self.payment}
        client.request.side_effect=lambda path,*args:self.responses[path]
        return client

    def test_repeated_invoice_and_suspended_account(self):
        client=self.mandate()
        reconcile(self.reg,'lotus',client)
        self.reg.change('/studios',dict(self.reg.records()['lotus'],suspended=True))
        reconcile(self.reg,'lotus',client)
        reconcile(self.reg,'lotus',client)
        self.assertEqual(1,len(self.reg.ledger()))
        self.assertTrue(self.reg.records()['lotus']['suspended'])
        self.assertEqual('Pro',self.reg.records()['lotus']['plan'])
        self.assertEqual(0,self.reg.snapshot()['monthly'])

    def test_reject_wrong_amount_and_refund(self):
        client=self.mandate()
        reconcile(self.reg,'lotus',client)
        for mutation in ({'amount':1},{'amount':250000,'amount_refunded':100}):
            self.payment.update(mutation)
            with self.assertRaises(ValueError):reconcile(self.reg,'lotus',client)
        self.assertEqual([],self.reg.ledger())
        self.assertEqual('Trial',self.reg.records()['lotus']['plan'])

    def test_test_mode_and_uncertain_creation(self):
        client=self.mandate()
        client.mode='test'
        reconcile(self.reg,'lotus',client)
        reconcile(self.reg,'lotus',client)
        self.assertEqual([],self.reg.ledger())
        self.assertEqual('Trial',self.reg.records()['lotus']['plan'])

    def test_ambiguous_creation_is_not_retried(self):
        client=self.mandate()
        client.request.side_effect=[self.responses['plans/plan_Demo'],TimeoutError()]
        with self.assertRaises(TimeoutError):reconcile(self.reg,'lotus',client)
        with self.assertRaises(ValueError):reconcile(self.reg,'lotus',client)
        self.assertEqual(2,client.request.call_count)


if __name__=='__main__':
    unittest.main()
