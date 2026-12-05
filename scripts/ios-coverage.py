#!/usr/bin/env python3
"""Fails when the iOS app's line coverage in a test run falls below MIN_LINE_COVERAGE.

Usage: scripts/ios-coverage.py <result bundle>.xcresult   (from `xcodebuild test -resultBundlePath ...`)
"""
import json
import subprocess
import sys

# Line coverage of the iosApp target, in percent. Raise it as coverage grows; lowering it is a bypass
# that scripts/analysis-exceptions.py reports.
MIN_LINE_COVERAGE = 92


def main():
    report = subprocess.run(
        ["xcrun", "xccov", "view", "--report", "--json", sys.argv[1]], capture_output=True, text=True, check=True
    ).stdout
    app = next(target for target in json.loads(report)["targets"] if target["name"] == "iosApp.app")
    coverage = 100 * app["lineCoverage"]
    print(f"iosApp line coverage: {coverage:.2f}% ({app['coveredLines']}/{app['executableLines']}), minimum {MIN_LINE_COVERAGE}%")
    if coverage < MIN_LINE_COVERAGE:
        sys.exit("iosApp line coverage is below the minimum: add tests rather than lowering it")


if __name__ == "__main__":
    main()
