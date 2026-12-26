import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import promote as p


def manifest(char):
    return {'revision': char*40, 'images': {s: 'sha256:'+char*64 for s in p.SERVICES}}


class Release(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        home = Path(tmp.name)
        self.history = home/'production-demo.json'
        self.uat = home/'uat.json'
        self.lock = (home/'lock').open('a')
        self.addCleanup(self.lock.close)
        mocks = patch.multiple(p, STATE=home, ROOT=home, make_target=lambda *args: args,
                               create=lambda *args: None, deploy=self.deploy)
        mocks.start()
        self.addCleanup(mocks.stop)
        self.fail_smoke = False

    def deploy(self, targets, data, before_apply=None, recovery=False):
        if before_apply:
            before_apply()
        if self.fail_smoke:
            raise SystemExit('smoke failure')

    def release(self, action, char, studio='demo'):
        p.apply(SimpleNamespace(action=action, revision=char*40, studio=studio), self.lock)

    def test_handoff(self):
        for char in 'ab':
            p.save(p.ROOT/'images.json', manifest(char))
            self.release('uat', char)
            self.release('production', char)
        with self.assertRaises(SystemExit):
            self.release('rollback', 'b')
        self.release('rollback', 'a')
        self.assertEqual(json.loads(self.history.read_text())['current'], manifest('a'))

    def test_failed_upgrade_recovers_last_good(self):
        p.save(self.uat, manifest('a'))
        self.release('production', 'a')
        self.fail_smoke = True
        p.save(self.uat, manifest('b'))
        with self.assertRaises(SystemExit):
            self.release('production', 'b')
        self.fail_smoke = False
        self.release('rollback', 'a')
        self.assertNotIn('pending', json.loads(self.history.read_text()))

    def test_failed_uat_revokes_approval(self):
        p.save(self.uat, manifest('a'))
        p.save(p.ROOT/'images.json', manifest('b'))
        self.fail_smoke = True
        with self.assertRaises(SystemExit):
            self.release('uat', 'b')
        self.assertFalse(self.uat.exists())

    def test_wrong_revision_slug_or_mutable_tag(self):
        p.save(self.uat, manifest('a'))
        with self.assertRaises(SystemExit):
            self.release('production', 'b')
        with self.assertRaises(SystemExit):
            self.release('production', 'a', '../other')
        bad = manifest('a')
        bad['images']['web'] = 'latest'
        with self.assertRaises(SystemExit):
            p.validate(bad, 'a'*40)


if __name__ == '__main__':
    unittest.main()
