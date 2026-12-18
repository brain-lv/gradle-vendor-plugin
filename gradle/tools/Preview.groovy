/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import com.sun.net.httpserver.HttpServer
import java.nio.file.Files

def root = new File('build/pages').toPath().toRealPath()
def server = HttpServer.create(new InetSocketAddress('127.0.0.1', 8000), 0)
server.createContext('/') { exchange ->
    try {
        def path = exchange.requestURI.path
        def file = root.resolve(path == '/' ? 'index.html' : path.substring(1)).normalize()
        if (!Files.isRegularFile(file) || !file.toRealPath().startsWith(root)) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        def types = [html:'text/html; charset=utf-8', css:'text/css', png:'image/png', svg:'image/svg+xml', xml:'application/xml']
        exchange.responseHeaders.set('Content-Type', types[file.fileName.toString().tokenize('.')[-1]] ?: 'application/octet-stream')
        exchange.sendResponseHeaders(200, exchange.requestMethod == 'HEAD' ? -1 : Files.size(file))
        if (exchange.requestMethod != 'HEAD') Files.copy(file, exchange.responseBody)
    } finally {
        exchange.close()
    }
}
server.start()
println 'Preview at http://127.0.0.1:8000/'
Runtime.runtime.addShutdownHook(new Thread({ server.stop(0) } as Runnable))
new java.util.concurrent.CountDownLatch(1).await()
