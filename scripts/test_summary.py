#!/usr/bin/env python3
"""汇总 surefire 报告，打印一行权威的测试总数；有失败或没有报告时以非零退出。

用法: test_summary.py [仓库根目录] [模块目录名]     （由 `make test`、`make test-module` 在 Maven 之后调用）
只读给定模块（未给定时为全部模块）的 target/surefire-reports；调用前该模块必须 clean 过，否则会混入已删除测试的旧报告。
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET

root = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
module = sys.argv[2] if len(sys.argv) > 2 else None
per, tot, failed = {}, dict(tests=0, failures=0, errors=0, skipped=0), []
classes = 0
for x in sorted(glob.glob(os.path.join(root, module or 'magicops-*', 'target', 'surefire-reports', 'TEST-*.xml'))):
    mod = x[len(root):].split(os.sep)[1]
    r = ET.parse(x).getroot()
    classes += 1
    for k in tot:
        n = int(r.get(k, 0) or 0)
        tot[k] += n
        per[mod] = per.get(mod, 0) + (n if k == 'tests' else 0)
    for tc in r.findall('testcase'):
        if tc.find('failure') is not None or tc.find('error') is not None:
            failed.append(f"{mod}: {r.get('name').split('.')[-1]}.{tc.get('name')}")

bad = tot['failures'] + tot['errors']
print('测试汇总: ' + (' | '.join(f'{m} {n}' for m, n in sorted(per.items())) if per else '没有 surefire 报告'))
print(f"TEST SUMMARY: {tot['tests']} tests, {tot['failures']} failures, {tot['errors']} errors, {tot['skipped']} skipped "
      f"({len(per)} modules, {classes} classes)")
for f in failed:
    print('  FAILED ' + f)
sys.exit(0 if per and tot['tests'] > 0 and not bad else 1)
