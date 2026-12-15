"""Turn connected-test JUnit XML into GitHub annotations. Usage: report_junit.py DIR real|control"""
import glob, sys, xml.etree.ElementTree as ET
d, mode = sys.argv[1], sys.argv[2]
esc = lambda s: s.replace('%', '%25').replace('\r', '').replace('\n', '%0A')
results = {}
for f in glob.glob(d + '/**/*.xml', recursive=True):
    for tc in ET.parse(f).getroot().iter('testcase'):
        fail = tc.find('failure') if tc.find('failure') is not None else tc.find('error')
        results[tc.get('name')] = None if fail is None else (fail.get('message') or fail.text or '')[:1500]
if not results:
    print(f'::error title={mode} runtime tests::no JUnit results found (instrumentation crashed or did not run)'); sys.exit(1)
bad = False
for name, failure in sorted(results.items()):
    if mode == 'real':
        if failure is None: print(f'::notice title=PASS {name}::real build passed at runtime')
        else: bad = True; print(f'::error title=FAIL {name}::{esc(failure)}')
    else:
        if failure is None: print(f'::warning title=control passed {name}::this test did NOT detect coroutines 1.10.2 on this emulator')
        else: print(f'::notice title=control failed as expected {name}::{esc(failure[:900])}')
if mode == 'control' and results.get('coroutineAbiRequiredBySdkIsPresent') is None:
    print('::error title=control::ABI test failed to detect the known-bad build'); bad = True
sys.exit(1 if bad else 0)
