"""Ephemeral GitHub-runner database and full real-MySQL tests; never runs on a user's DB."""
from pathlib import Path
import os,secrets,socket,subprocess,time,uuid

ROOT=Path(__file__).resolve().parent.parent
IMAGE='mysql:8.4.13@sha256:dda33f32f0a2dce4cdbf3ffc3ea4db2a99d8f3fa4f22ad41986995f5b9fa46e5'

def main():
    if os.environ.get('CI')!='true' or os.environ.get('GITHUB_ACTIONS')!='true':
        raise SystemExit('This bootstrap runs only in an ephemeral GitHub Actions runner; local databases are untouched.')
    if os.name=='nt':raise SystemExit('The workflow requires an isolated Linux GitHub runner.')
    with socket.socket() as probe:
        if probe.connect_ex(('127.0.0.1',3308))==0:raise SystemExit('Port 3308 already owned; refusing to use it.')
    private=ROOT/'work'/('ci-'+uuid.uuid4().hex);private.mkdir(parents=True,mode=0o700)
    rootpw,app,migrator,jwt=(secrets.token_hex(32) for _ in range(4))
    envfile=private/'mysql.env';envfile.write_text('MYSQL_ROOT_PASSWORD='+rootpw+'\nMYSQL_DATABASE=neighbortrade_backend_test\n',encoding='utf-8');envfile.chmod(0o600)
    container='neighbortrade-ci-'+uuid.uuid4().hex
    created=False;bootstrap=None
    url='jdbc:mysql://127.0.0.1:3308/neighbortrade_backend_test?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false'
    def run(args,**kw):return subprocess.run(args,cwd=ROOT,check=True,**kw)
    def sql(query,check=True):
        result=subprocess.run(['docker','exec','-i',container,'sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 --batch --skip-column-names'],input=query,text=True,capture_output=True)
        if check and result.returncode:raise RuntimeError('CI database SQL failed; credential-bearing output withheld.')
        return result
    try:
        run(['docker','info'],stdout=subprocess.DEVNULL)
        # Only the disposable CI container runs without binary logs. This lets the
        # schema-scoped migrator create rollback-test triggers without global SUPER.
        run(['docker','run','--detach','--rm','--name',container,'--publish','127.0.0.1:3308:3306','--env-file',str(envfile),IMAGE,'--skip-log-bin','--default-time-zone=+00:00'],stdout=subprocess.DEVNULL);created=True
        deadline=time.monotonic()+150
        while time.monotonic()<deadline:
            if sql('SELECT 1;',check=False).returncode==0:break
            time.sleep(2)
        else:raise RuntimeError('Ephemeral MySQL did not become ready')
        if sql("SELECT @@GLOBAL.log_bin").stdout.strip() != "0":
            raise RuntimeError("Ephemeral test server must allow schema-scoped fault injection")
        sql("CREATE USER 'neighbortrade_app'@'%' IDENTIFIED BY '"+app+"'; CREATE USER 'neighbortrade_migrator'@'%' IDENTIFIED BY '"+migrator+"'; GRANT ALL PRIVILEGES ON neighbortrade_backend_test.* TO 'neighbortrade_migrator'@'%';")
        run(['./mvnw','-B','-f','backend/pom.xml','-DskipTests','package'])
        env=os.environ.copy();env.update(DB_URL=url,DB_USERNAME='neighbortrade_migrator',DB_PASSWORD=migrator,FLYWAY_DB_URL=url,FLYWAY_DB_USERNAME='neighbortrade_migrator',FLYWAY_DB_PASSWORD=migrator,JWT_SECRET=jwt)
        # Bootstrap migration in a non-web JVM, with tasks disabled. No runtime API is exposed with DDL credentials.
        jar=ROOT/'backend/target/neighbortrade-backend-0.1.0-SNAPSHOT.jar'
        with (private/'migration.log').open('w',encoding='utf-8') as log:
            bootstrap=subprocess.Popen(['java','-jar',str(jar),'--spring.main.web-application-type=none','--neighbortrade.tasks.enabled=false'],cwd=ROOT/'backend',env=env,stdout=log,stderr=subprocess.STDOUT)
            deadline=time.monotonic()+90
            while time.monotonic()<deadline:
                state=sql('SELECT COUNT(*) FROM neighbortrade_backend_test.flyway_schema_history WHERE success=1 AND version IN (\'1\',\'2\',\'3\',\'4\',\'5\',\'6\',\'7\',\'8\',\'9\',\'10\',\'11\',\'12\',\'13\',\'14\',\'15\',\'16\',\'17\',\'18\',\'19\');',check=False)
                if state.returncode==0 and state.stdout.strip()=='19':break
                if bootstrap.poll() is not None:raise RuntimeError('Migration JVM exited before V19; review the private runner migration log.')
                time.sleep(1)
            else:raise RuntimeError('CI migration did not reach V19')
            bootstrap.terminate();bootstrap.wait(timeout=20);bootstrap=None
        grants=(ROOT/'backend/scripts/grant-app.sql').read_text(encoding='utf-8').replace('neighbortrade_dev.','neighbortrade_backend_test.').replace("@'127.0.0.1'","@'%'")
        sql(grants)
        env=os.environ.copy();env.update(TEST_DB_URL=url,TEST_DB_USERNAME='neighbortrade_app',TEST_DB_PASSWORD=app,TEST_FLYWAY_DB_URL=url,TEST_FLYWAY_DB_USERNAME='neighbortrade_migrator',TEST_FLYWAY_DB_PASSWORD=migrator,JWT_SECRET=jwt)
        run(['./mvnw','-B','-f','backend/pom.xml','-Pcoverage','verify'],env=env)
    finally:
        if bootstrap is not None and bootstrap.poll() is None:
            bootstrap.terminate()
            try:bootstrap.wait(timeout=20)
            except subprocess.TimeoutExpired:bootstrap.kill();bootstrap.wait()
        if created:subprocess.run(['docker','rm','--force',container],cwd=ROOT,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        # Only this job's generated credential file is removed. No recursive directory cleanup.
        envfile.unlink(missing_ok=True)

if __name__=='__main__':main()
