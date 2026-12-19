import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))

from release_announcement import load_notes, make_payload, next_version


class ReleaseAnnouncementTest(unittest.TestCase):
    def notes(self, **changes):
        return {'breaking': [], 'features': [], 'fixes': [], 'maintenance': [], **changes}

    def test_highest_impact_applies_once(self):
        self.assertEqual('1.1.1', next_version('1.1.0', self.notes(fixes=['修复历史版本'])))
        self.assertEqual('1.2.0', next_version('1.1.8', self.notes(
            features=['座次表', '课程表'], fixes=['历史版本'])))
        self.assertEqual('2.0.0', next_version('1.9.7', self.notes(
            breaking=['旧导入格式需要迁移'], features=['座次表'])))
        self.assertEqual('1.10.0', next_version('1.9.9', self.notes(features=['课程表'])))
        self.assertEqual('1.1.1', next_version('1.1.0', self.notes(maintenance=['减少后台请求'])))
        with self.assertRaises(ValueError):
            next_version('1.01.0', self.notes(fixes=['修复']))

    def test_notes_must_match_revision(self):
        with TemporaryDirectory() as directory:
            file = Path(directory) / 'notes.json'
            file.write_text(json.dumps({'revision': 'abc', 'features': ['座次表']}), encoding='utf-8')
            with self.assertRaisesRegex(ValueError, 'bundle revision'):
                load_notes(file, 'different')
            notes = load_notes(file, 'abc')
            payload = make_payload('abc', '1.1.0', notes)
            self.assertEqual('1.2.0', payload['version'])
            self.assertIn('## 新增功能', payload['announcement'])
            self.assertIn('座次表', payload['items'])
            self.assertNotIn('## 问题修复', payload['announcement'])


if __name__ == '__main__':
    unittest.main()
