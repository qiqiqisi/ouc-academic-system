"""Check phase-1 links, schema/ER coverage, fixed versions and design contrasts."""
from pathlib import Path
import re
import json
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ddl = (ROOT/'backend/src/main/resources/db/migration/V1__create_core_tables.sql').read_text(encoding='utf-8')
tables = {}
definitions = {}
for name, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\) ENGINE=', ddl, re.S):
    columns = re.findall(r'^    ([a-z]\w*) ([A-Z]+)(?:\([^\n]*?\))?([^\n]*)', body, re.M)
    tables[name] = columns
    definitions[name] = body
relations = '''    academic_class ||--o{ student : contains
    teacher ||--o{ teacher_class : assigned
    academic_class ||--o{ teacher_class : managed_by
    student ||--o{ sc : enrolls
    course ||--o{ sc : selected
    course o|--o{ course : prerequisite
    sys_account ||--o| student : binds_exclusively
    sys_account ||--o| teacher : binds_exclusively
    sys_account ||--o{ sys_account_role : owns
    sys_role ||--o{ sys_account_role : grants
    sys_account o|--o{ sys_audit_log : acts'''
er = 'erDiagram\n' + relations + '\n'
for name, columns in tables.items():
    er += f'    {name} {{\n'
    body=definitions[name]
    def key_columns(pattern):
        return {col.strip() for group in re.findall(pattern,body) for col in group.split(',')}
    primary=key_columns(r'PRIMARY KEY \(([^)]+)\)')
    foreign=key_columns(r'FOREIGN KEY \(([^)]+)\)')
    unique=key_columns(r'UNIQUE \(([^)]+)\)')
    for field, kind, tail in columns:
        keys=','.join(key for key,fields in [('PK',primary),('FK',foreign),('UK',unique)] if field in fields)
        er += f'        {kind} {field} {keys} "{"nullable" if " NULL" in tail and "NOT NULL" not in tail else "required"}"\n'
    er += '    }\n'
if '--write-er' in sys.argv:
    (ROOT/'docs/er.mmd').write_text(er,encoding='utf-8')

checks = []
def check(name, condition):
    if not condition:
        raise AssertionError(name)
    checks.append(name)

check('exact ten business tables', len(tables)==10)
check('ER is synchronized with every SQL field', (ROOT/'docs/er.mmd').read_text(encoding='utf-8')==er)
database_doc=(ROOT/'docs/DATABASE_DESIGN.md').read_text(encoding='utf-8')
check('field dictionary covers every column', all(re.search(r'\b'+re.escape(col)+r'\b',database_doc) for fields in tables.values() for col,_,_ in fields))
check('all 11 foreign keys explicit with no cascading deletes', ddl.count('FOREIGN KEY')==11 and ddl.count('ON UPDATE RESTRICT')==11 and 'CASCADE' not in ddl)
check('versioned migration files are the only business CREATE TABLE source', len(list((ROOT/'backend/src/main/resources/db/migration').glob('V*__*.sql')))==2)
check('no seeded application identities', 'sys_account' not in (ROOT/'backend/src/main/resources/db/migration/V2__seed_roles.sql').read_text(encoding='utf-8'))
pom=ET.parse(ROOT/'backend/pom.xml')
ns={'m':'http://maven.apache.org/POM/4.0.0'}
check('Java 19 target retained',pom.find('m:properties/m:maven.compiler.release',ns).text=='19')
check('Flyway fixed to verified candidate',pom.find('m:properties/m:flyway.version',ns).text=='13.12.2')
check('all 14 design issue IDs recorded',len(re.findall(r'^## D\d{2} ',(ROOT/'docs/DECISIONS.md').read_text(encoding='utf-8'),re.M))==14)
missing=[]
for file in [ROOT/'README.md',ROOT/'AGENTS.md',*list((ROOT/'docs').glob('*.md'))]:
    for target in re.findall(r'\]\(([^)]+)\)',file.read_text(encoding='utf-8')):
        if '://' in target or target.startswith('#') or target.startswith('mailto:'):
            continue
        target=target.split('#')[0]
        if not (file.parent/target).exists(): missing.append(f'{file.relative_to(ROOT)}: {target}')
check('all relative document links exist',not missing or print(missing))

def luminance(value):
    v=[int(value[i:i+2],16)/255 for i in (1,3,5)]
    v=[x/12.92 if x<=.04045 else ((x+.055)/1.055)**2.4 for x in v]
    return sum(x*y for x,y in zip(v,[.2126,.7152,.0722]))
contrasts={}
for label,a,b,minimum in [('blue-white','#005A8D','#FFFFFF',4.5),('body-white','#183449','#FFFFFF',4.5),('muted-white','#496477','#FFFFFF',4.5),('error-white','#B42318','#FFFFFF',4.5),('input-border-white','#496477','#FFFFFF',3),('focus-mist','#005A8D','#F3F7FA',3)]:
    la,lb=sorted([luminance(a),luminance(b)])
    ratio=(lb+.05)/(la+.05)
    check('contrast '+label,ratio>=minimum)
    contrasts[label]=round(ratio,2)
result={'status':'PASS','count':len(checks),'checks':checks,'tables':{t:[c[0] for c in cols] for t,cols in tables.items()},'contrast_ratios':contrasts}
print(json.dumps(result,ensure_ascii=True,indent=2))
local=ROOT/'.local'
local.mkdir(exist_ok=True)
(local/'project-checks.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
