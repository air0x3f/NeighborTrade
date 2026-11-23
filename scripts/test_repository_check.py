import contextlib
import io
from pathlib import Path
import subprocess
import tempfile
import unittest

from check_repository import ROOT, check, excluded


class RepositoryCheckTests(unittest.TestCase):
    def test_local_paths(self):
        for path in ['.env', 'backend/.env.dev', '.secrets/demo-accounts.json',
                     'backend/target/app.jar', 'work/report', '交付资料/x.zip',
                     'client.PFX', 'demo.bundle', 'frontend/node_modules/file']:
            with self.subTest(path=path):
                self.assertTrue(excluded(path))

    def test_source_and_templates(self):
        for path in ['.env.example', 'backend/.env.example', 'mvnw',
                     'scripts/prepare_secrets.py', 'docs/architecture/架构设计说明书.md']:
            self.assertFalse(excluded(path))

    def test_staged_secret_still_detected_after_edit(self):
        scratch = (ROOT / 'work' / 'git-tests').resolve()
        if not scratch.is_relative_to(ROOT):
            self.fail('Unsafe temporary directory')
        scratch.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=scratch) as tmp:
            root = Path(tmp)
            subprocess.run(['git', 'init', '-q', '-b', 'main'], cwd=root, check=True)
            sample = root / 'settings.txt'
            marker = 'sk-' + 'a' * 32
            sample.write_text(marker, encoding='utf-8')
            subprocess.run(['git', 'add', '--', sample.name], cwd=root, check=True)
            sample.write_text('redacted', encoding='utf-8')
            output = io.StringIO()
            with contextlib.redirect_stderr(output), contextlib.redirect_stdout(output):
                self.assertEqual(check(root), 1)
                subprocess.run(['git', 'add', '--', sample.name], cwd=root, check=True)
                self.assertEqual(check(root), 0)
            self.assertNotIn(marker, output.getvalue())
            self.assertIn(sample.name, output.getvalue())


if __name__ == '__main__':
    unittest.main()
