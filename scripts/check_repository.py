"""Check the Git index, including force-added files. Never display file contents."""
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
PRIVATE_DIRS = {'.secrets', '.tools', 'node_modules', 'target', 'dist', 'work',
                '__pycache__', '交付资料', 'backups'}
PRIVATE_NAMES = {'assistant.properties', 'demo-accounts.json', 'app_password',
                 'mysql_root_password', 'migrator_password', 'jwt_secret'}
PRIVATE_SUFFIXES = ('.pem', '.key', '.p12', '.jks', '.pfx', '.bundle', '.secret',
                    '.local', '.log', '.dump', '.sql.gz')
TOKEN = re.compile(
    rb'-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED )?PRIVATE KEY-----'
    rb'|\b(?:sk-|gh[pousr]_|github_pat_)[A-Za-z0-9_-]{24,}'
    rb'|\beyJ[\w-]{20,}\.[\w-]{20,}\.[\w-]{16,}'
)


def excluded(name: str) -> bool:
    path = PurePosixPath(name.casefold())
    return bool(PRIVATE_DIRS.intersection(path.parts) or path.name in PRIVATE_NAMES
                or path.name.endswith(PRIVATE_SUFFIXES)
                or (path.name.startswith('.env') and path.name != '.env.example'))


def check(root: Path) -> int:
    records = subprocess.check_output(['git', 'ls-files', '--stage', '-z'], cwd=root)
    problems = []
    count = 0
    # Read each staged blob by object ID. A later edit on disk must not mask a leak.
    with subprocess.Popen(['git', 'cat-file', '--batch'], cwd=root,
                          stdin=subprocess.PIPE, stdout=subprocess.PIPE) as git:
        for record in records.split(b'\0'):
            if not record:
                continue
            header, raw_path = record.split(b'\t', 1)
            mode, oid, stage = header.split()
            path = raw_path.decode('utf-8')
            count += 1
            if excluded(path) or mode not in (b'100644', b'100755') or stage != b'0':
                problems.append(path)
                continue
            git.stdin.write(oid + b'\n')
            git.stdin.flush()
            obj, kind, size = git.stdout.readline().split()
            if obj != oid or kind != b'blob':
                raise RuntimeError('Unexpected Git object')
            body = git.stdout.read(int(size))
            if len(body) != int(size) or git.stdout.read(1) != b'\n':
                raise RuntimeError('Incomplete Git object')
            if TOKEN.search(body):
                problems.append(path)
        git.stdin.close()
        if git.wait():
            raise RuntimeError('git cat-file failed')
    if not count:
        raise RuntimeError('Empty index')
    for path in problems:
        print('Review staged file:', repr(path), file=sys.stderr)
    print(f'Checked {count} staged files, flagged {len(problems)}.')
    return int(bool(problems))


if __name__ == '__main__':
    sys.exit(check(ROOT))
