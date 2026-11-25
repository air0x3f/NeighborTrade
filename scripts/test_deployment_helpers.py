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

if __name__=='__main__':unittest.main()
