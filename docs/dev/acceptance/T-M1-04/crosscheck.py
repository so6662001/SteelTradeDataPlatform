#!/usr/bin/env python3
"""把行政区划的初始数据（V46）和一份公开整理的区划数据逐行比对：代码、名称、层级、上级。

用法：python3 docs/dev/acceptance/T-M1-04/crosscheck.py
要能访问 raw.githubusercontent.com。对照数据是 GitHub 上 modood/Administrative-divisions-of-China 的
dist/provinces.json、dist/cities.json（它整理自国家统计局的统计用区划代码），不是官方文件本身。
有差异时退出码 1。
"""
import json
import pathlib
import re
import sys
import urllib.request

BASE = "https://raw.githubusercontent.com/modood/Administrative-divisions-of-China/master/dist/"
ROOT = pathlib.Path(__file__).resolve().parents[4]
SEED = ROOT / "deploy/migration/tidb/biz/V46__md_region_seed.sql"
# 对照数据里没有、国家标准里有的三个省级代码
NOT_IN_REFERENCE = {"710000": "台湾省", "810000": "香港特别行政区", "820000": "澳门特别行政区"}


def fetch(name):
    with urllib.request.urlopen(BASE + name, timeout=30) as response:
        return json.load(response)


def main():
    seed = {}
    pattern = re.compile(r"\('(\d{6})', '([^']+)', (\d), '(\d*)', '(\w+)'")
    for match in pattern.finditer(SEED.read_text(encoding="utf-8")):
        seed[match.group(1)] = (match.group(2), int(match.group(3)), match.group(4))
    reference = {}
    for province in fetch("provinces.json"):
        reference[province["code"] + "0000"] = (province["name"], 1, "")
    for city in fetch("cities.json"):
        reference[city["code"] + "00"] = (city["name"], 2, city["provinceCode"] + "0000")

    only_seed = sorted(set(seed) - set(reference))
    only_reference = sorted(set(reference) - set(seed))
    differ = sorted(code for code in set(seed) & set(reference) if seed[code] != reference[code])
    unexpected = [code for code in only_seed if NOT_IN_REFERENCE.get(code) != seed[code][0]]

    print(f"初始数据 {len(seed)} 行，对照数据 {len(reference)} 行")
    print(f"两边都有并且代码、名称、层级、上级全部一致：{len(set(seed) & set(reference)) - len(differ)} 行")
    print(f"两边都有但不一致：{len(differ)} 行 {[(c, seed[c], reference[c]) for c in differ]}")
    print(f"只在初始数据里：{[(c, seed[c][0]) for c in only_seed]}")
    print(f"只在对照数据里：{[(c, reference[c][0]) for c in only_reference]}")
    return 1 if differ or only_reference or unexpected else 0


if __name__ == "__main__":
    sys.exit(main())
