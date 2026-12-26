package com.neighbortrade.common.bootstrap;

import org.flywaydb.core.Flyway;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.Connection;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;
import java.util.Map;
import java.util.Set;
import java.net.URI;
import java.net.URLDecoder;

/** One-shot migration/provisioning entry point. The web runtime never receives root/migrator secrets. */
public final class MigrationCli {
    static final int TARGET=19;
    static String allowedVersions(){
        return java.util.stream.IntStream.rangeClosed(1,TARGET).mapToObj(i->"'"+i+"'")
                .collect(java.util.stream.Collectors.joining(","));
    }
    private MigrationCli() { }
    public static void main(String[] args) throws Exception {
        String url=System.getenv("MIGRATION_DB_URL");
        validateTarget(url);
        String migrator=readSecret(System.getenv("MIGRATION_PASSWORD_FILE"));
        try(Connection connection=DriverManager.getConnection(url,"neighbortrade_migrator",migrator)) {
            verifyServer(connection,url);
            try(var probe=connection.createStatement();var tables=probe.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='flyway_schema_history'")) {
                tables.next();
                if(tables.getInt(1)>0)try(var statement=connection.createStatement();var versions=statement.executeQuery("SELECT COUNT(*) FROM flyway_schema_history WHERE success=1 AND version NOT IN ("+allowedVersions()+")")) {
                    versions.next();if(versions.getInt(1)>0)throw new IllegalStateException("Unexpected migration history; refusing provisioning");
                }
            }
        }
        Flyway.configure().dataSource(url,"neighbortrade_migrator",migrator).locations("classpath:db/migration")
                .target(Integer.toString(TARGET)).baselineOnMigrate(false).cleanDisabled(true).load().migrate();
        String root=readSecret(System.getenv("BOOTSTRAP_ROOT_PASSWORD_FILE"));
        try(Connection connection=DriverManager.getConnection(url,"root",root)) {
            verifyServer(connection,url);
            String host=url.startsWith("jdbc:mysql://db:3306/")?"%":"127.0.0.1";
            try(var input=MigrationCli.class.getResourceAsStream("/deployment/grant-app.sql")) {
                if(input==null)throw new IllegalStateException("Missing scoped application grants");
                applyRuntimeGrants(connection,new String(input.readAllBytes(),StandardCharsets.UTF_8),host);
            }
        }
        System.out.println("V1-V19 validated/applied; runtime DML grants installed on 102 business tables. No migration credential is needed by the web runtime.");
    }
    static void validateTarget(String url) {
        if(url==null || !url.startsWith("jdbc:mysql://"))throw new IllegalArgumentException("Missing isolated JDBC target");
        URI uri=URI.create(url.substring(5));
        boolean target=("db".equals(uri.getHost()) && uri.getPort()==3306) || ("127.0.0.1".equals(uri.getHost()) && uri.getPort()==3308);
        if(!target || uri.getUserInfo()!=null || !"/neighbortrade_dev".equals(uri.getPath()) || uri.getFragment()!=null)
            throw new IllegalArgumentException("Only the isolated container DB or local development 3308 schema is allowed");
        Map<String,String> allowed=Map.of("useUnicode","true","characterEncoding","UTF-8","serverTimezone","UTC","allowPublicKeyRetrieval","true","useSSL","false");
        for(String pair:(uri.getRawQuery()==null?"":uri.getRawQuery()).split("&")) {
            if(pair.isEmpty())continue;String[] entry=pair.split("=",2);
            String key=URLDecoder.decode(entry[0],StandardCharsets.UTF_8),value=entry.length==2?URLDecoder.decode(entry[1],StandardCharsets.UTF_8):"";
            if(!value.equals(allowed.get(key)))throw new IllegalArgumentException("Unexpected JDBC connection option");
        }
    }
    private static void verifyServer(Connection connection,String url) throws Exception {
        try(var statement=connection.createStatement();var result=statement.executeQuery("SELECT @@version,@@port,DATABASE()")) {
            result.next();int expected=url.startsWith("jdbc:mysql://db:")?3306:3308;
            if(!result.getString(1).startsWith("8.4.") || result.getInt(2)!=expected || !"neighbortrade_dev".equals(result.getString(3)))throw new IllegalStateException("Unexpected database target");
        }
    }
    private static String readSecret(String file) throws Exception {
        if(file==null)throw new IllegalArgumentException("Missing secret file configuration");
        Path path=Path.of(file);if(Files.size(path)>4096)throw new IllegalArgumentException("Invalid secret file");
        String secret=Files.readString(path,StandardCharsets.UTF_8).strip();
        if(!secret.matches("[0-9a-f]{64,128}"))throw new IllegalArgumentException("Use the generated hexadecimal local deployment secrets");
        return secret;
    }
    static void applyRuntimeGrants(Connection connection,String sql,String host) throws Exception {
        if(!Set.of("%","127.0.0.1").contains(host))throw new IllegalArgumentException("Unexpected runtime account host");
        var pattern=Pattern.compile("GRANT (SELECT(?:, INSERT)?(?:, UPDATE)?(?:, DELETE)?) ON neighbortrade_dev\\.`([a-z_]+)` TO 'neighbortrade_app'@'127\\.0\\.0\\.1';");
        var rights=new java.util.HashMap<String,String>();
        var tables=new LinkedHashSet<String>();
        for(String line:sql.lines().toList()) {
            line=line.trim();if(line.isEmpty() || line.startsWith("--"))continue;
            var match=pattern.matcher(line);if(!match.matches())throw new IllegalArgumentException("Unexpected statement in runtime grants");
            String name=match.group(2);
            String permissions=switch(name){
                case "ops_catalog" -> "SELECT, UPDATE";
                case "account_risk_reviews","ops_commands" -> "SELECT, INSERT";
                case "ops_downloads" -> "SELECT, INSERT, DELETE";
                case "account_closures","account_cleanup_items","account_risk_cases","ops_content","ops_reports","ops_participation" -> "SELECT, INSERT, UPDATE";
                default -> "SELECT, INSERT, UPDATE, DELETE";
            };
            if(!permissions.equals(match.group(1)) || !tables.add(name))throw new IllegalArgumentException("Invalid table grant");
            rights.put(name,permissions);
        }
        if(tables.size()!=102 || tables.contains("flyway_schema_history"))throw new IllegalArgumentException("Expected exactly 102 business table grants");
        String grantee="'neighbortrade_app'@'"+host+"'";
        Set<String> dml=Set.of("SELECT","INSERT","UPDATE","DELETE");
        try(var statement=connection.prepareStatement("SELECT PRIVILEGE_TYPE FROM information_schema.USER_PRIVILEGES WHERE GRANTEE=? AND PRIVILEGE_TYPE<>'USAGE'")) {
            statement.setString(1,grantee);try(var privileges=statement.executeQuery()) {
                if(privileges.next())throw new IllegalStateException("Runtime account has global privileges; review before provisioning");
            }
        }
        var broad=new LinkedHashSet<String>();
        try(var statement=connection.prepareStatement("SELECT PRIVILEGE_TYPE FROM information_schema.SCHEMA_PRIVILEGES WHERE GRANTEE=? AND TABLE_SCHEMA='neighbortrade_dev'")) {
            statement.setString(1,grantee);try(var privileges=statement.executeQuery()) {
                while(privileges.next()) {String privilege=privileges.getString(1);if(!dml.contains(privilege))throw new IllegalStateException("Runtime account has schema DDL or grant privileges");broad.add(privilege);}
            }
        }
        try(var statement=connection.prepareStatement("SELECT TABLE_NAME,PRIVILEGE_TYPE FROM information_schema.TABLE_PRIVILEGES WHERE GRANTEE=? AND TABLE_SCHEMA='neighbortrade_dev'")) {
            statement.setString(1,grantee);try(var privileges=statement.executeQuery()) {
                while(privileges.next())if(!tables.contains(privileges.getString(1)) || !java.util.List.of(rights.get(privileges.getString(1)).split(", ")).contains(privileges.getString(2)))throw new IllegalStateException("Runtime account has unexpected table privileges");
            }
        }
        try(var statement=connection.createStatement()) {
            if(!broad.isEmpty())statement.execute("REVOKE "+String.join(",",broad)+" ON neighbortrade_dev.* FROM 'neighbortrade_app'@'"+host+"'");
            for(String table:tables)statement.execute("GRANT "+rights.get(table)+" ON neighbortrade_dev.`"+table+"` TO 'neighbortrade_app'@'"+host+"'");
        }
    }
}
