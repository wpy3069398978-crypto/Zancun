"""Read-only resource coverage and format checks for the two supported app languages."""
from pathlib import Path
import re,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parent.parent
def resources(folder):
    rows={}
    for file in (root/'app/src/main/res'/folder).glob('*.xml'):
        for item in ET.parse(file).getroot():
            if item.tag in ['string','plurals']:
                assert item.get('name') not in rows,item.get('name')
                rows[item.get('name')]=item
    return rows
en=resources('values');zh=resources('values-zh')
assert set(en)==set(zh),('Resource mismatch',set(en)^set(zh))
for key in en:
    def formats(node):return sorted(re.findall(r'%\d+\$[dsf]', ''.join(node.itertext())))
    assert formats(en[key])==formats(zh[key]),('Format mismatch',key)
    if key!='language_native_zh':assert not re.search('[\u4e00-\u9fff]',''.join(en[key].itertext())),('Chinese in English UI',key)
refs=set();hardcoded=[]
extractor = root/'app/src/main/java/com/stash/app/data/SmartExtract.kt'
for file in (root/'app/src/main/java').rglob('*.kt'):
    source=file.read_text(encoding='utf-8')
    refs.update(re.findall(r'R\.string\.([a-zA-Z_][a-zA-Z_0-9]*)',source))
    # The pure Kotlin extractor contains Chinese input patterns and canonical backup labels.
    # Display labels are resolved separately through R.string in the Compose UI.
    if file == extractor: continue
    for number,line in enumerate(source.splitlines(),1):
        if re.search('[\u4e00-\u9fff]',line) and not line.strip().startswith(('//','*')):hardcoded.append((str(file.relative_to(root)),number))
assert not refs-set(en),('Missing resources',refs-set(en))
assert not hardcoded,hardcoded
print(f'PASS {len(en)} bilingual string/plural resources; format arguments match; UI text is localized')
