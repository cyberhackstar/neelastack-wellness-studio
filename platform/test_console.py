import datetime as dt
import tempfile
import unittest
from pathlib import Path
from console import Registry, today
from prepare import prepare


class ConsoleTest(unittest.TestCase):
    def setUp(self):
        temp=tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root=Path(temp.name)
        self.registry=Registry(self.root/'registry')
        self.row=dict(slug='lotus',domain='lotus.example.com',port=4181,email='owner@example.com',
                      name='Lotus',instructor='Maya',revision=0,modules=['team'],suspended=False,
                      plan='Trial',fee=0,until=str(today()),color='#132b21')
        self.registry.change('/studios',self.row)

    def test_isolation(self):
        for patch in ({'slug':'another'},{'slug':'another','port':4182},{'slug':'another','domain':'other.example.com'},
                      {'revision':1,'domain':'moved.example.com'},{'slug':'../root'},{'revision':1,'modules':['unknown']}):
            with self.assertRaises(ValueError):
                self.registry.change('/studios',dict(self.row,**patch))
        self.registry.change('/studios',dict(self.row,slug='other',port=4182,domain='other.example.com'))
        settings=[]
        for slug in ('lotus','other'):
            env=self.root/(slug+'.env')
            prepare(self.registry.root,slug,env,self.root/'media')
            self.assertEqual(0o600,env.stat().st_mode & 0o777)
            settings.append(dict(line.split('=',1) for line in env.read_text().splitlines()
                                 if '=' in line and not line.startswith('#')))
            with self.assertRaises(ValueError):
                prepare(self.registry.root,slug,env,self.root/'media')
        for key in ['DB_PASSWORD','ADMIN_PASSWORD','MANAGED_STUDIO','MEDIA_DIRECTORY','PUBLIC_SITE_URL','POLICY_DIRECTORY']:
            self.assertNotEqual(settings[0][key],settings[1][key])
        self.assertEqual({'policy.json'},set(p.name for p in Path(settings[0]['POLICY_DIRECTORY']).iterdir()))

    def test_receipts_and_expiry(self):
        self.registry.change('/studios',dict(self.row,revision=1,fee=2100,plan='Custom'))
        self.assertEqual(2100,self.registry.snapshot()['monthly'])
        receipt=dict(slug='lotus',amount=1000,reference='R1',date=str(today()))
        self.registry.change('/receipts',receipt)
        with self.assertRaises(ValueError):
            self.registry.change('/receipts',receipt)
        self.registry.change('/studios',dict(self.row,revision=2,until=str(today()-dt.timedelta(days=1))))
        data=self.registry.snapshot()
        self.assertEqual((0,1000,'Expired'),(data['monthly'],data['collected'],data['studios'][0]['state']))


if __name__=='__main__':
    unittest.main()
