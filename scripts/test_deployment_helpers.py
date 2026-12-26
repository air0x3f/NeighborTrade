import unittest,tempfile,importlib.util,sys
from pathlib import Path
from prepare_secrets import prepare,NAMES

PROJECT_ROOT=Path(__file__).resolve().parents[1]
TEMP_ROOT=(PROJECT_ROOT/'work/helper-tests').resolve()
if not TEMP_ROOT.is_relative_to(PROJECT_ROOT):raise RuntimeError('Test scratch path escaped project')
TEMP_ROOT.mkdir(parents=True,exist_ok=True)

class LocalSecretTests(unittest.TestCase):
    def fixture(self):
        temp=tempfile.TemporaryDirectory(dir=TEMP_ROOT);root=Path(temp.name).resolve()
        assert root.parent==TEMP_ROOT
        self.addCleanup(temp.cleanup)
        (root/'backend').mkdir();(root/'backend/pom.xml').write_text('<project/>');(root/'docker-compose.yml').write_text('services: {}')
        return root
    def test_v20_resumes_partial_demo_without_recreating_users(self):
        import json, os, runpy
        from unittest.mock import patch
        from contextlib import redirect_stdout
        from io import StringIO
        folder = self.fixture()
        launcher = PROJECT_ROOT / 'scripts/v20.py'
        (folder/'demo-accounts.json').write_text('{}')
        saved = folder/'demo-products.json'
        saved.write_text('{"1":{"listed":true}}')
        with patch.dict(os.environ, NT_V20_SLOT=""), patch.object(sys, 'argv', [str(launcher), 'demo']), patch(
                'prepare_secrets.secret_folder', return_value=folder), patch(
                'subprocess.run') as run, redirect_stdout(StringIO()):
            runpy.run_path(str(launcher))
            self.assertEqual(run.call_count, 1)
            self.assertEqual(Path(run.call_args.args[0][1]).name, 'seed_demo_products.py')
            self.assertEqual(os.environ['FRONTEND_PORT'], '18021')
            self.assertEqual(os.environ['COMPOSE_PROJECT_NAME'], 'neighbortrade-v20')
            saved.write_text(json.dumps({i: {'listed': i < 5, 'submitted': True} for i in range(1, 6)}))
            run.reset_mock()
            runpy.run_path(str(launcher))
            run.assert_not_called()

    def test_v20_rejects_other_slot_secrets(self):
        import os
        from unittest.mock import patch
        from prepare_secrets import secret_folder
        root = self.fixture()
        with patch.dict(os.environ, COMPOSE_PROJECT_NAME="neighbortrade-v20-restore", NT_SECRET_PREFIX="v20/"):
            with self.assertRaises(ValueError):
                secret_folder(root)
            os.environ["NT_SECRET_PREFIX"] = "v20-restore/"
            self.assertEqual(secret_folder(root), root / ".secrets/v20-restore")

    def test_v19_resumes_partial_demo_without_recreating_users(self):
        import json, os, runpy
        from unittest.mock import patch
        from contextlib import redirect_stdout
        from io import StringIO
        folder = self.fixture()
        launcher = PROJECT_ROOT / 'scripts/v19.py'
        (folder/'demo-accounts.json').write_text('{}')
        saved = folder/'demo-products.json'
        saved.write_text('{"1":{"listed":true}}')
        with patch.dict(os.environ), patch.object(sys, 'argv', [str(launcher), 'demo']), patch(
                'prepare_secrets.secret_folder', return_value=folder), patch(
                'subprocess.run') as run, redirect_stdout(StringIO()):
            runpy.run_path(str(launcher))
            self.assertEqual(run.call_count, 1)
            self.assertEqual(Path(run.call_args.args[0][1]).name, 'seed_demo_products.py')
            self.assertEqual(os.environ['FRONTEND_PORT'], '18020')
            self.assertEqual(os.environ['COMPOSE_PROJECT_NAME'], 'neighbortrade-v19')
            saved.write_text(json.dumps({i: {'listed': i < 5, 'submitted': True} for i in range(1, 6)}))
            run.reset_mock()
            runpy.run_path(str(launcher))
            run.assert_not_called()

    def test_v19_must_use_its_own_secret_directory(self):
        from unittest.mock import patch
        import prepare_secrets as config
        root = self.fixture()
        with patch.dict(config.os.environ, COMPOSE_PROJECT_NAME='neighbortrade-v19', NT_SECRET_PREFIX='v19/'):
            self.assertEqual(config.secret_folder(root), root/'.secrets'/'v19')
            for prefix in ('', 'v18/', '../v19/'):
                config.os.environ['NT_SECRET_PREFIX'] = prefix
                with self.assertRaises(ValueError):
                    config.secret_folder(root)
            config.os.environ.update(COMPOSE_PROJECT_NAME='neighbortrade-v18', NT_SECRET_PREFIX='v19/')
            with self.assertRaises(ValueError):
                config.secret_folder(root)

    def test_v18_resumes_partial_demo_without_recreating_users(self):
        import json, os, runpy
        from unittest.mock import patch
        from contextlib import redirect_stdout
        from io import StringIO
        folder = self.fixture()
        launcher = PROJECT_ROOT / 'scripts/v18.py'
        (folder/'demo-accounts.json').write_text('{}')
        saved = folder/'demo-products.json'
        saved.write_text('{"1":{"listed":true}}')
        with patch.dict(os.environ), patch.object(sys, 'argv', [str(launcher), 'demo']), patch(
                'prepare_secrets.secret_folder', return_value=folder), patch(
                'subprocess.run') as run, redirect_stdout(StringIO()):
            runpy.run_path(str(launcher))
            self.assertEqual(run.call_count, 1)
            self.assertEqual(Path(run.call_args.args[0][1]).name, 'seed_demo_products.py')
            self.assertEqual(os.environ['FRONTEND_PORT'], '18019')
            self.assertEqual(os.environ['COMPOSE_PROJECT_NAME'], 'neighbortrade-v18')
            saved.write_text(json.dumps({i: {'listed': i < 5, 'submitted': True} for i in range(1, 6)}))
            run.reset_mock()
            runpy.run_path(str(launcher))
            run.assert_not_called()

    def test_v18_must_use_its_own_secret_directory(self):
        from unittest.mock import patch
        import prepare_secrets as config
        root = self.fixture()
        with patch.dict(config.os.environ, COMPOSE_PROJECT_NAME='neighbortrade-v18', NT_SECRET_PREFIX='v18/'):
            self.assertEqual(config.secret_folder(root), root/'.secrets'/'v18')
            for prefix in ('', 'v17/', '../v18/'):
                config.os.environ['NT_SECRET_PREFIX'] = prefix
                with self.assertRaises(ValueError):
                    config.secret_folder(root)
            config.os.environ.update(COMPOSE_PROJECT_NAME='neighbortrade-v17', NT_SECRET_PREFIX='v18/')
            with self.assertRaises(ValueError):
                config.secret_folder(root)

    def test_bailian_workspace_and_key_are_local_only(self):
        from unittest.mock import patch
        import configure_bailian as config
        from io import StringIO
        root = self.fixture()
        target = root / 'assistant' / 'assistant.properties'
        url = 'https://ws-example.cn-beijing.maas.aliyuncs.com/compatible-mode/v1'
        dummy = 'sk-' + 'workspace.' + 'x' * 24
        with patch.dict(config.os.environ), patch.object(config, 'secret_folder', return_value=root), \
                patch.object(config.sys.stdin, 'isatty', return_value=True), \
                patch.object(config, 'getpass', return_value=dummy), \
                patch('builtins.input', side_effect=['YES',url]), patch('sys.stdout', new_callable=StringIO) as stdout:
            config.main()
            self.assertNotIn(dummy, stdout.getvalue())
            self.assertIn(url, target.read_text())
            self.assertIn(dummy, target.read_text())
            with self.assertRaises(SystemExit):
                config.main()
            self.assertIn(dummy, target.read_text())

    def test_bailian_rejects_wrong_base_before_prompting_for_key(self):
        from unittest.mock import patch
        import configure_bailian as config
        root = self.fixture()
        with patch.dict(config.os.environ), patch.object(config, 'secret_folder', return_value=root), \
                patch.object(config.sys.stdin, 'isatty', return_value=True), patch.object(config, 'getpass') as prompt, \
                patch('builtins.input', side_effect=['YES','https://ws-example.cn-beijing.maas.aliyuncs.com/apps/anthropic']), \
                patch('builtins.print'):
            with self.assertRaises(SystemExit):
                config.main()
            prompt.assert_not_called()
            self.assertFalse((root / 'assistant' / 'assistant.properties').exists())

    def test_random_values_are_distinct_and_existing_credentials_are_preserved(self):
        root=self.fixture();self.assertEqual(set(prepare(root)),set(NAMES));folder=root/'.secrets'
        values={name:(folder/name).read_bytes() for name in NAMES};self.assertEqual(len(set(values.values())),4)
        self.assertEqual(prepare(root),[]);self.assertEqual(values,{name:(folder/name).read_bytes() for name in NAMES});self.assertEqual(prepare(root,True),[])
    def test_invalid_existing_file_is_not_overwritten_and_no_partial_set_is_created(self):
        root=self.fixture();folder=root/'.secrets';folder.mkdir();(folder/'jwt_secret').write_text('do-not-overwrite')
        with self.assertRaises(ValueError):prepare(root)
        self.assertEqual([p.name for p in folder.iterdir()],['jwt_secret']);self.assertEqual((folder/'jwt_secret').read_text(),'do-not-overwrite')
    def test_check_only_has_no_file_creation_side_effect(self):
        root=self.fixture()
        with self.assertRaises(ValueError):prepare(root,True)
        self.assertFalse((root/'.secrets').exists())
    def test_wrong_project_is_rejected(self):
        with tempfile.TemporaryDirectory(dir=TEMP_ROOT) as directory:
            assert Path(directory).resolve().parent==TEMP_ROOT
            with self.assertRaises(ValueError):prepare(Path(directory))
    def test_project_owner_must_match_even_for_stopped_containers(self):
        from run_stack import check_owner
        root = self.fixture()
        def metadata(path):
            return {"Config": {"Labels": {"com.docker.compose.project.working_dir": str(path)}}}
        check_owner(root, [])
        check_owner(root, [metadata(root)])
        for other in [metadata(root.parent), {}]:
            with self.assertRaises(SystemExit):
                check_owner(root, [metadata(root), other])

    def test_existing_database_volume_does_not_generate_replacement_keys(self):
        from run_stack import prepare_for_start
        from unittest.mock import patch
        root = self.fixture()
        config = '{"volumes":{"mysql_data":{"name":"existing_mysql"}}}'
        with patch("run_stack.subprocess.check_output", side_effect=[config, "existing_mysql"]):
            with self.assertRaises(SystemExit):
                prepare_for_start("docker", root)
        self.assertFalse((root / ".secrets").exists())
        with patch("run_stack.subprocess.check_output", side_effect=[config, "other_mysql"]):
            prepare_for_start("docker", root)
        self.assertEqual(prepare(root, check=True), [])

    def test_demo_scripts_respect_configured_loopback_port(self):
        from demo_endpoint import frontend_url
        port = {"published": "18321", "host_ip": "127.0.0.1"}
        config = {"services": {"frontend": {"ports": [port]}}}
        self.assertEqual(frontend_url(config), "http://127.0.0.1:18321")
        with self.assertRaises(SystemExit):
            frontend_url(config, "http://127.0.0.1:18000")
        port["host_ip"] = "0.0.0.0"
        with self.assertRaises(SystemExit):
            frontend_url(config)

    def test_seed_covers_all_intents_and_preserves_two_bundle_candidates(self):
        from seed_demo_products import sample_intent
        rows = [sample_intent(i) for i in range(1, 6)]
        self.assertEqual([r["intentType"] for r in rows[:4]], ["SALE", "EXCHANGE", "GIFT", "SALE"])
        self.assertTrue(rows[1]["exchangeTerms"])
        self.assertEqual(rows[2]["price"], 0)

    def test_demo_file_failure_keeps_previous_state_and_removes_temporary_copy(self):
        from demo_state import write_state
        import json
        root = self.fixture()
        path = root / "demo.json"
        write_state(path, {"id": "123"})
        before = set(root.iterdir())
        with self.assertRaises(TypeError):
            write_state(path, {"id": object()})
        self.assertEqual(json.loads(path.read_text()), {"id": "123"})
        self.assertEqual(set(root.iterdir()), before)
        write_state(path, {"id": "456"})
        self.assertEqual(json.loads(path.read_text()), {"id": "456"})

    def test_smoke_rejects_invalid_origin_and_missing_authentication(self):
        from smoke_stack import smoke
        from unittest.mock import patch
        from io import BytesIO
        for invalid in ["http://localhost:123@other", "http://127.0.0.1:0", "http://localhost:80/path"]:
            with self.assertRaises(ValueError):
                smoke(invalid, 0)
        def page(url, timeout):
            data = b'{"code":"OK","data":[{}]}' if url.endswith("tree") else b'<div id="app">'
            result = BytesIO(data)
            result.status = 200
            return result
        with patch("smoke_stack.urllib.request.urlopen", side_effect=page):
            with self.assertRaisesRegex(RuntimeError, "unexpectedly public"):
                smoke("http://127.0.0.1:18000", 0)

if __name__=='__main__':unittest.main()
