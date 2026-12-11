/**
 * 校验「数据库表列」与「后端实体字段」是否严格一一对应。
 * 双向检查：表里有列但实体没字段（会被静默忽略）、实体有字段但表里没列（运行时报错）。
 */
const fs = require('fs')
const path = require('path')
const { spawnSync } = require('child_process')

const MYSQL = process.env.MYSQL_BIN ||
  'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe'
const BACKEND = path.resolve(__dirname, '../..')
const ENTITY_DIR = path.join(BACKEND, 'src/main/java/com/devlog/entity')
const database = process.env.DB_NAME || 'blog_db'
if (!/^[A-Za-z0-9_]+$/.test(database)) throw new Error('Invalid DB_NAME')
if (!process.env.MYSQL_PWD && !process.env.DB_PASSWORD) throw new Error('Set DB_PASSWORD or MYSQL_PWD')

function runSql(sql) {
  const result = spawnSync(MYSQL, ['--host=' + (process.env.DB_HOST || '127.0.0.1'), '--user=' + (process.env.DB_USERNAME || 'root'), '-N', '--default-character-set=utf8mb4'], {
    input: sql,
    encoding: 'utf8',
    env: { ...process.env, MYSQL_PWD: process.env.DB_PASSWORD || process.env.MYSQL_PWD },
  })
  if (result.error || result.status !== 0) throw new Error(result.error?.message || result.stderr)
  return result.stdout
    .trim()
    .split(/\r?\n/)
    .filter(Boolean)
    .map((l) => l.split('\t'))
}

const camelToSnake = (s) => s.replace(/[A-Z]/g, (c) => '_' + c.toLowerCase())

/* ---------- 1. 取数据库真实列 ---------- */
const rows = runSql(`
SELECT table_name, column_name, column_type, is_nullable
FROM information_schema.columns
WHERE table_schema = '${database}'
AND generation_expression = ''
ORDER BY table_name, ordinal_position;
`)
const dbColumns = {}
for (const [table, col, type] of rows) {
  ;(dbColumns[table] = dbColumns[table] || []).push({ col, type })
}

/* ---------- 2. 解析实体字段 ---------- */
const entities = {}
for (const file of fs.readdirSync(ENTITY_DIR).filter((f) => f.endsWith('.java'))) {
  const text = fs.readFileSync(path.join(ENTITY_DIR, file), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/[^\r\n]*/g, '')
  const tableMatch = /@TableName\("([^"]+)"\)/.exec(text)
  if (!tableMatch) continue
  const table = tableMatch[1]
  const lines = text.split(/\r?\n/)
  const fields = []
  const transient = []
  lines.forEach((line, i) => {
    // 同时匹配 `private String x;` 与 `private List<String> y = new ArrayList<>();`，
    // 后者带初始化器，漏掉的话「由 Service 组装的非表列字段」会列不全
    const m = /^\s*private\s+[\w<>,\s\[\]]+\s+(\w+)\s*[=;]/.exec(line)
    if (!m) return
    const name = m[1]
    // 往回看 3 行，判断是不是被标了「不存在于表中」
    const previousField = lines.slice(0, i).findLastIndex(l => /^\s*private\s+/.test(l))
    const lookback = lines.slice(previousField + 1, i).join(' ')
    if (/@TableField\(exist\s*=\s*false\)/.test(lookback)) transient.push(name)
    else fields.push(name)
  })
  entities[table] = { file, fields, transient }
}

/* ---------- 3. 双向比对 ---------- */
let problems = 0
const tables = [...new Set([...Object.keys(dbColumns), ...Object.keys(entities)])].sort()

for (const table of tables) {
  if (table === 'schema_migrations') continue // Migration metadata has no business entity.
  const db = dbColumns[table] || []
  const ent = entities[table]
  console.log(`\n[表 ${table}]`)

  if (!ent) {
    console.log(`  ✗ 数据库里有这张表，但没有任何实体映射它`)
    problems++
    continue
  }

  const dbCols = new Set(db.map((c) => c.col))
  const entCols = new Set(ent.fields.map(camelToSnake))

  const missingField = db.filter((c) => !entCols.has(c.col))
  const missingColumn = ent.fields.filter((f) => !dbCols.has(camelToSnake(f)))

  console.log(`  实体 ${path.basename(ent.file)} · 表列 ${db.length} 个 / 持久字段 ${ent.fields.length} 个`)

  if (missingField.length) {
    console.log(`  ✗ 表里有列但实体没有对应字段（会被静默忽略）：`)
    missingField.forEach((c) => console.log(`      ${c.col} (${c.type})`))
    problems++
  }
  if (missingColumn.length) {
    console.log(`  ✗ 实体有字段但表里没有该列（运行时会报 Unknown column）：`)
    missingColumn.forEach((f) => console.log(`      ${f} -> ${camelToSnake(f)}`))
    problems++
  }
  if (ent.transient.length) {
    console.log(`  · 非表列字段（@TableField(exist=false)，由 Service 组装）：${ent.transient.join(', ')}`)
  }
  if (!missingField.length && !missingColumn.length) {
    const pairs = db.map((c) => c.col).join(', ')
    console.log(`  ✓ 逐列对齐：${pairs}`)
  }
}

console.log(`\n结论：${problems === 0 ? '表列与实体字段完全对应' : `发现 ${problems} 处不对应`}`)
process.exit(problems === 0 ? 0 : 1)
