// Creates only an isolated verification database. Never resets or migrates blog_db.
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const root = path.resolve(__dirname, '../..');
const localPath = path.join(root, 'blog-backend/src/main/resources/application-local.yml');
const local = fs.existsSync(localPath) ? fs.readFileSync(localPath, 'utf8') : '';
const password = process.env.DB_PASSWORD || local.match(/^\s+password:\s*["']?([^\r\n"']+)/m)?.[1]?.trim();
if (!password) throw new Error('Set DB_PASSWORD or configure application-local.yml');
const database = 'devlog_refactor_test_' + Date.now();
const mysql = process.env.MYSQL_EXE || 'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe';
function sql(source, db = database) {
  const args = ['--host=127.0.0.1', '--user=' + (process.env.DB_USERNAME || 'root'), '--default-character-set=utf8mb4', '--batch', '--skip-column-names'];
  if (db) args.push('--database=' + db);
  const out = spawnSync(mysql, args, { input: source, encoding: 'utf8', env: { ...process.env, MYSQL_PWD: password }, maxBuffer: 8 * 1024 * 1024 });
  if (out.error || out.status !== 0) throw new Error(out.error?.message || out.stderr);
  return out.stdout.trim();
}
try {
  let schema = fs.readFileSync(path.join(root, 'blog-backend/database/01_schema.sql'), 'utf8');
  // Exercise the actual upgrade from the legacy schema, not only a fresh schema.
  schema = schema.split('-- BEGIN NEW TABLES')[0]
    .replace(/^.*(?:`category_id`|`allow_comments`|`hero_title`|`hero_subtitle`|`hero_image`|`announcement`|`footer_text`|`icp`).*\r?\n/gm, '')
    .replaceAll('`blog_db`', '`' + database + '`');
  sql(schema, null);
  sql(fs.readFileSync(path.join(root, 'blog-backend/database/02_seed.sql'), 'utf8').replaceAll('`blog_db`', '`' + database + '`'));
  const snapshot = () => sql('SELECT id,slug,SHA2(content,256),user_id FROM articles ORDER BY id; SELECT id,email,password,role FROM users ORDER BY id; SELECT * FROM article_tags ORDER BY article_id,tag_id;');
  const before = snapshot();
  const migration = fs.readFileSync(path.join(root, 'blog-backend/database/05_core_blog.sql'), 'utf8');
  sql(migration); sql(migration);
  const timeline = fs.readFileSync(path.join(root, 'blog-backend/database/07_article_timeline.sql'), 'utf8');
  sql(timeline); sql(timeline);
  if (snapshot() !== before) throw new Error('Legacy content changed during migration');
  const mapping = spawnSync(process.execPath, [path.join(root,'blog-backend/database/tools/check-entity-mapping.cjs')], {encoding:'utf8',env:{...process.env,DB_NAME:database,DB_PASSWORD:password,MYSQL_BIN:mysql}});
  if (mapping.status !== 0) throw new Error(mapping.stdout + mapping.stderr);
  sql(fs.readFileSync(path.join(root, 'blog-backend/database/06_core_seed.sql'), 'utf8'));
  const fresh = database + '_fresh';
  sql(fs.readFileSync(path.join(root, 'blog-backend/database/01_schema.sql'),'utf8').replaceAll('`blog_db`','`'+fresh+'`'),null);
  sql(migration,fresh);
  sql(timeline,fresh);
  fs.mkdirSync(path.join(root, '.artifacts'), { recursive: true });
  fs.writeFileSync(path.join(root, '.artifacts/database.json'), JSON.stringify({ database }, null, 2));
  console.log(JSON.stringify({ database, migrationRuns: 2, legacyDataPreserved: true, freshInstall: 'passed', entityMapping: 'passed', tables: sql('SHOW TABLES;').split(/\r?\n/) }, null, 2));
} catch(e) { console.error(e.message); process.exitCode = 1; }
