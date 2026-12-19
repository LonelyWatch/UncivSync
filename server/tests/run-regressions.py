"""Run real pipeline and client city-merger regressions with an unpublished save fixture."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('server_jar', type=Path)
    parser.add_argument('save_fixture', type=Path)
    args = parser.parse_args()
    jar, save = args.server_jar.resolve(strict=True), args.save_fixture.resolve(strict=True)
    sources = Path(__file__).resolve().parent
    build = sources.parent / 'build'
    build.mkdir(exist_ok=True)
    java_home = os.environ.get('JAVA_HOME')
    suffix = '.exe' if os.name == 'nt' else ''
    def tool(name):
        return str(Path(java_home) / 'bin' / (name + suffix)) if java_home else name
    with tempfile.TemporaryDirectory(prefix='city-regressions-', dir=build) as temp:
        root = Path(temp)
        classes = root / 'classes'
        classes.mkdir()
        subprocess.run([tool('javac'), '--release', '21', '-encoding', 'UTF-8',
                        '-cp', str(jar), '-d', str(classes),
                        str(sources / 'CityConquestRegression.java'),
                        str(sources / 'CityOwnershipVisionRegression.java'),
                        str(sources / 'CivilizationTakeoverRegression.java'),
                        str(sources / 'SpectatorSyncRegression.java'),
                        str(sources / 'RepeatedCityConquestRegression.java')], check=True)
        for test in ('CityConquestRegression', 'CityOwnershipVisionRegression', 'CivilizationTakeoverRegression', 'SpectatorSyncRegression', 'RepeatedCityConquestRegression'):
            runtime = root / test
            runtime.mkdir()
            subprocess.run([tool('java'), '-Xmx3g', '-cp', os.pathsep.join((str(classes), str(jar))),
                            test, str(jar), str(runtime), str(save)], check=True)


if __name__ == '__main__':
    main()
