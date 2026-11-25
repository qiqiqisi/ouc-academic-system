"""Check documentation links, active schema/ER coverage, versions and design contrasts."""
from pathlib import Path
import re
import json
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
migrations = ROOT/'backend/src/main/resources/db/migration'
sources = {p.name.split("__")[0]: p.read_text(encoding="utf-8") for p in sorted(migrations.glob("V*__*.sql"))}
tables = {}
definitions = {}
historical = {"teacher_class", "teacher_course", "enrollment_window", "enrollment_request", "sc"}
for name, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\) ENGINE=', "\n".join(sources.values()), re.S):
    if name in historical:
        continue
    columns = re.findall(r'^    ([a-z]\w*) ([A-Z]+)(?:\([^\n]*?\))?([^\n]*)', body, re.M)
    tables[name] = {field: (kind, tail) for field, kind, tail in columns}
    definitions[name] = body

# DDL changes to the V1 profile and class tables are applied in migration order.
for migration in sources.values():
    for name, action in re.findall(r"ALTER TABLE (\w+)\s+(.*?);", migration, re.S):
        if name not in tables:
            continue
        for field in re.findall(r"DROP COLUMN (\w+)", action):
            tables[name].pop(field)
        for field, kind, tail in re.findall(
            r"(?:ADD COLUMN|MODIFY) (\w+) ([A-Z]+)(?:\(\d+\))?(?: UNSIGNED)? ((?:NOT )?NULL)", action
        ):
            tables[name][field] = (kind, " " + tail)
        definitions[name] += "\n" + action

relations = """    department ||--o{ academic_class : contains
    department ||--o{ teacher : employs
    department ||--o{ course_department : owns
    course ||--o{ course_department : listed_under
    academic_class ||--o{ student : contains
    academic_term ||--o{ course_offering : opens
    course ||--o{ course_offering : offered_as
    course o|--o{ course : prerequisite
    course_offering ||--o{ teaching_slot : meets
    course_offering ||--o{ offering_teacher : assigned
    teacher ||--o{ offering_teacher : teaches
    course_offering ||--o{ section_enrollment : enrolls
    student ||--o{ section_enrollment : studies
    course_offering ||--o{ section_request : requested
    student ||--o{ section_request : submits
    academic_term ||--o{ award_round : schedules
    award_round ||--o{ award_application : receives
    student ||--o{ award_application : applies
    sys_account ||--o{ profile_request : submits
    student o|--o{ profile_request : student_subject
    teacher o|--o{ profile_request : teacher_subject
    sys_account ||--o| student : binds_exclusively
    sys_account ||--o| teacher : binds_exclusively
    sys_account ||--o{ sys_account_role : holds
    sys_role ||--o{ sys_account_role : grants
    sys_account o|--o{ sys_audit_log : acts"""
er = 'erDiagram\n' + relations + '\n'
for name, columns in tables.items():
    er += f'    {name} {{\n'
    body = definitions[name]

    def key_columns(pattern):
        return {col.strip() for group in re.findall(pattern, body) for col in group.split(',')}

    primary = key_columns(r'PRIMARY KEY\s*\(([^)]+)\)')
    foreign = key_columns(r'FOREIGN KEY\s*\(([^)]+)\)')
    # A composite unique key pertains to its tuple, so mark participating fields.
    unique = key_columns(r'(?<!DROP INDEX )UNIQUE(?: KEY \w+)?\s*\(([^)]+)\)')
    if name == "academic_class":
        unique = {"department_id", "class_name", "enrollment_year"}
    for field, (kind, tail) in columns.items():
        keys = ','.join(key for key, present in [
            ('PK', field in primary or "PRIMARY KEY" in tail),
            ('FK', field in foreign),
            ('UK', field in unique or bool(re.search(r"\bUNIQUE\b", tail))),
        ] if present)
        er += f'        {kind} {field} {keys} "{"nullable" if " NULL" in tail and "NOT NULL" not in tail else "required"}"\n'
    er += '    }\n'
if '--write-er' in sys.argv:
    (ROOT/'docs/er.mmd').write_text(er,encoding='utf-8')

checks = []
def check(name, condition):
    if not condition:
        raise AssertionError(name)
    checks.append(name)

check('twenty active business tables', len(tables)==20)
check('ER is synchronized with every SQL field', (ROOT/'docs/er.mmd').read_text(encoding='utf-8')==er)
database_doc=(ROOT/'docs/DATABASE_DESIGN.md').read_text(encoding='utf-8')
check('field dictionary covers every column', all(
    re.search(r'\b'+re.escape(field)+r'\b',database_doc) for columns in tables.values() for field in columns))
check('no live foreign key cascades', all('CASCADE' not in definition for definition in definitions.values()))
check('legacy relationship foreign keys are detached', all(
    'DROP FOREIGN KEY ' + key in sources['V3'] + sources['V4']
    for key in ('fk_tc_teacher', 'fk_tc_class', 'fk_sc_student', 'fk_sc_course',
                'fk_teaching_teacher', 'fk_teaching_course', 'fk_request_student', 'fk_request_course')))
check('six consecutive migrations', list(sources)==['V1', 'V2', 'V3', 'V4', 'V5', 'V6'])
check('no seeded application identities in migrations', 'sys_account' not in sources['V2'])
pom=ET.parse(ROOT/'backend/pom.xml')
ns={'m':'http://maven.apache.org/POM/4.0.0'}
check('Java 19 target retained',pom.find('m:properties/m:maven.compiler.release',ns).text=='19')
check('Flyway fixed to verified candidate',pom.find('m:properties/m:flyway.version',ns).text=='13.12.2')
decisions = re.findall(r'^## D(\d{2}) ', (ROOT/'docs/DECISIONS.md').read_text(encoding='utf-8'), re.M)
check('design issue IDs are consecutive', len(decisions) >= 14 and decisions == [f'{number:02}' for number in range(1, len(decisions) + 1)])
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
workspace = (ROOT/'ouc-academic-system/src/workspace.css').read_text(encoding='utf-8')
colors = dict(re.findall(r'^  --([\w-]+): (#[0-9a-f]{6});', workspace, re.M))
ratios = [('blue-white','#005A8D','#FFFFFF',4.5),('body-white','#183449','#FFFFFF',4.5),
          ('muted-white','#496477','#FFFFFF',4.5),('error-white','#B42318','#FFFFFF',4.5),
          ('input-border-white','#496477','#FFFFFF',3),('focus-mist','#005A8D','#F3F7FA',3),
          ('workspace-control-white',colors['control'],'#ffffff',3),
          ('workspace-muted-canvas',colors['muted'],colors['canvas'],4.5),
          ('workspace-primary-white',colors['blue'],'#ffffff',4.5)]
for label,a,b,minimum in ratios:
    la,lb=sorted([luminance(a),luminance(b)])
    ratio=(lb+.05)/(la+.05)
    check('contrast '+label,ratio>=minimum)
    contrasts[label]=round(ratio,2)
result={'status':'PASS','count':len(checks),'checks':checks,'tables':{t:[c for c in cols] for t,cols in tables.items()},'contrast_ratios':contrasts}
print(json.dumps(result,ensure_ascii=True,indent=2))
local=ROOT/'.local'
local.mkdir(exist_ok=True)
(local/'project-checks.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
