import json,sqlite3,re
from pathlib import Path
r=Path(__file__).resolve().parents[1]
base=r/'app/schemas/com.hinz.ideamap.data.IdeaMapDatabase'
s7=json.loads((base/'7.json').read_text(encoding='utf-8'))['database']['entities']
s8=json.loads((base/'8.json').read_text(encoding='utf-8'))['database']['entities']
a=sqlite3.connect(':memory:');b=sqlite3.connect(':memory:');a.execute('PRAGMA foreign_keys=ON');b.execute('PRAGMA foreign_keys=ON')
for entity in s7:a.execute(entity['createSql'].replace('${TABLE_NAME}',entity['tableName']))
for entity in s8:b.execute(entity['createSql'].replace('${TABLE_NAME}',entity['tableName']))
a.execute("INSERT INTO sessions(id,createdAt,audioPath,sampleRate,durationMs,status,channels,bitsPerSample,rawTranscript) VALUES('saved',1,'/local.wav',16000,1000,'RECORDED',1,16,'fictional old transcript')")
src=(r/'app/src/main/java/com/hinz/ideamap/data/DatabaseMigrations.kt').read_text(encoding='utf-8').split('val MIGRATION_7_8')[1]
for sql in re.findall(r'db.execSQL\("([^"]+)"\)',src):a.execute(sql)
for entity in s8:
 table=entity['tableName']
 assert a.execute(f'PRAGMA table_info({table})').fetchall()==b.execute(f'PRAGMA table_info({table})').fetchall(),table
 assert a.execute(f'PRAGMA foreign_key_list({table})').fetchall()==b.execute(f'PRAGMA foreign_key_list({table})').fetchall(),table
assert a.execute("SELECT rawTranscript FROM sessions WHERE id='saved'").fetchone()[0]=='fictional old transcript'
a.execute("INSERT INTO redactions(sessionId,revision,source,preview,mappingJson,state,scanModel,model) VALUES('saved','rev','source','preview','{}','PREVIEW','local','')")
dao=(r/'app/src/main/java/com/hinz/ideamap/redaction/RedactionData.kt').read_text(encoding='utf-8')
claim=re.search(r'@Query\("(UPDATE redactions SET state=\'SENDING\'.*?)"\)',dao).group(1)
args={'id':'saved','revision':'rev','time':1,'model':'gemini-test'}
assert a.execute(claim,args).rowcount==1
assert a.execute(claim,args).rowcount==0
recover=re.search(r'@Query\("(UPDATE redactions SET state=\'INTERRUPTED\'.*?)"\)',dao).group(1)
a.execute(recover)
restart=re.search(r'@Query\("(UPDATE redactions SET revision=:revision.*?)"\)',dao).group(1)
assert a.execute(restart,{'id':'saved','revision':'new','source':'x','preview':'x','mapping':'{}','scanModel':'local'}).rowcount==0
a.execute("DELETE FROM sessions WHERE id='saved'")
assert a.execute('SELECT COUNT(*) FROM redactions').fetchone()[0]==0
print('SQLite migration 7->8 matches Room schema; existing transcript, atomic one-send claim, terminal recovery and cascade checks passed.')
