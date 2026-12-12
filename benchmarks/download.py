# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
"""Time first use of a pinned download on loopback, after run.py."""
import http.server
import json
from pathlib import Path
import shutil
import statistics
import sys
import threading
import time

sys.dont_write_bytecode = True
sys.path.insert(0, 'samples')
from run import gradle, root


class Delivery(http.server.BaseHTTPRequestHandler):
    def do_HEAD(self):
        if self.path != '/' + self.server.archive.name:
            self.send_error(404)
            return False
        self.send_response(200)
        self.send_header('Content-Length', str(self.server.archive.stat().st_size))
        self.end_headers()
        return True

    def do_GET(self):
        if self.do_HEAD():
            with self.server.archive.open('rb') as archive:
                shutil.copyfileobj(archive,self.wfile)
            self.server.downloaded = True


def measure(n, position):
    folder = root/'build/half'/str(n)/position
    app = folder/'plugin'
    archive = folder/'sdk/build/distributions/vendor-sdk-1.0.zip'
    digest = Path(str(archive)+'.sha256').read_text().split()[0]
    times = []
    config = app/'vendor.local.properties'
    previous = config.read_bytes()
    try:
        for i in range(5):
            for rel in ['build','.vendor','.gradle/configuration-cache']:
                if (app/rel).exists():
                    shutil.rmtree(app/rel)
            with http.server.ThreadingHTTPServer(('127.0.0.1',0),Delivery) as server:
                server.archive = archive
                server.downloaded = False
                config.write_text(f"""vendor.version=1.0
vendor.cacheMode=project
vendor.verify=false
vendor.sha256={digest}
vendor.url=http://127.0.0.1:{server.server_port}/{archive.name}
""")
                threading.Thread(target=server.serve_forever,daemon=True).start()
                try:
                    start = time.perf_counter()
                    output = gradle(app,'measure','--no-build-cache','--max-workers=2')
                    times.append(round(time.perf_counter()-start,3))
                    if not server.downloaded or f'COUNTS={n//2}/{n}' not in output:
                        raise RuntimeError('Expected a fresh GET and a filtered classpath')
                finally:
                    server.shutdown()
    finally:
        config.write_bytes(previous)
    return times


results = {}
for size in [10,100,200]:
    results[size] = {}
    for position in ['beginning','middle','end']:
        times = measure(size,position)
        results[size][position] = times
        Path('benchmarks/download.json').write_text(json.dumps(results,indent=2)+'\n')
        print(size,position,statistics.median(times),flush=True)
