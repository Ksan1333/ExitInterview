import com.ksan.exitinterview.engine.LocalTransport
import com.ksan.exitinterview.engine.Pack
import com.ksan.exitinterview.engine.RoomClient
import com.ksan.exitinterview.engine.Rules
import com.ksan.exitinterview.engine.ServerAddress
import com.ksan.exitinterview.engine.Session
import com.ksan.exitinterview.engine.Update
import kotlin.system.exitProcess

/** Checks of engine parts that have nothing to do with the stages (so this file is free of spoilers). */
fun main() {
    var fails = 0
    fun check(ok: Boolean, what: String) {
        println((if (ok) "ok    " else "FAIL  ") + what)
        if (!ok) fails++
    }
    val p = ServerAddress::parse
    val host = "https://abc123.lambda-url.ap-southeast-2.on.aws"
    check(p("$host/k/0123abcdef") == Pair("$host/", "0123abcdef"), "the URL a deploy prints gives the address and the key")
    check(p("  $host/k/0123abcdef/\n") == Pair("$host/", "0123abcdef"), "spaces around it and a closing slash are fine")
    check(p("$host/#0123abcdef") == Pair("$host/", "0123abcdef"), "the older form with # still works")
    check(p("http://192.168.0.5:8080/#") == Pair("http://192.168.0.5:8080/", ""), "a server on your own computer needs no key")
    check(p("http://192.168.0.5:8080/k/abc") == Pair("http://192.168.0.5:8080/", "abc"), "a port is kept")
    check(p("https://sub.site.example/k/a_b-C9") == Pair("https://sub.site.example/", "a_b-C9"), "a host with an s in it is read whole")
    check(p("$host/") == null && p(host) == null && p("$host/k/") == null, "an address without a key is refused")
    check(p("$host/k/abc/build.json") == null && p("$host/x/k/abc") == null && p("$host/k/a b") == null, "other paths are refused")
    check(p("") == null && p("abc") == null && p("ftp://x/k/abc") == null && p("https:///k/abc") == null && p("https://#k") == null, "text that is not a server is refused")
    check(ServerAddress.host("$host/k/0123abcdef") == "abc123.lambda-url.ap-southeast-2.on.aws" && ServerAddress.host("nonsense") == "", "the host is shown without the key")
    val b = ServerAddress::base
    check(b("$host/") == "$host/" && b(host) == "$host/" && b("  $host\n") == "$host/", "the built-in address is read with or without a closing slash")
    check(b("http://192.168.0.5:8080") == "http://192.168.0.5:8080/", "a built-in address keeps its port")
    check(b("") == null && b("abc") == null && b("https://") == null && b("$host/#k") == null && b("$host/?k=1") == null, "an empty or odd built-in address is refused")
    // The room code two players meet in (the same values Node gives). Changing it would part players who already play.
    val c = ServerAddress::roomCodeOf
    check(c("main", "テスト合言葉") == "m106d8902ccb82f09b26b9f1c", "the passphrase gives a fixed room code")
    check(c("main", "  ﾃｽﾄ合言葉　") == c("main", "テスト合言葉"), "half-width kana and spaces around the passphrase do not matter")
    check(c("main", "ＡＢＣ１２３") == "m07183eef3cb60ff65e7426f3" && c("main", "ABC123") == c("main", "ＡＢＣ１２３"), "full-width and half-width letters give the same room")
    check(c("test", "テスト合言葉") == "m8ccab5c1b6f36b9b6b162362", "a test room never meets a real one with the same passphrase")
    check(c("main", "") == null && c("main", "   ") == null, "an empty passphrase gives no room")
    check(c("main", "abc") != c("main", "ABC"), "upper and lower case letters are different")
    check(c("main", "x")!!.length == 25 && ServerAddress.isPassphraseRoom(c("main", "x")!!) && !ServerAddress.isPassphraseRoom("0427"),
        "a passphrase room code is m and 24 characters, unlike a numbered room")
    check(c("main2", "テスト合言葉") == "mfcf013badef451394b60719a" && c("test2", "テスト合言葉") == "m2aca8940373e6f058f37d8a8",
        "episode 2 has its own fixed room codes")
    check(listOf("main", "test", "main2", "test2").map { c(it, "テスト合言葉") }.toSet().size == 4,
        "the same passphrase meets in a different room in each episode and test room")

    // a tiny pack written here, for the parts of the engine that every episode shares
    fun packOf(json: String): Pack {
        val js = json.toByteArray(Charsets.UTF_8)
        val head = "EIP1".toByteArray(Charsets.US_ASCII) +
            byteArrayOf((js.size ushr 24).toByte(), (js.size ushr 16).toByte(), (js.size ushr 8).toByte(), js.size.toByte())
        return Pack.fromPlain(head + js)
    }
    val tiny = packOf(
        """{"v":1,"start":{"main":1},"stages":{"1":{"start":"a"}},"views":{"a":{"st":1,"bg":"a","name":"A","layers":[],"texts":[],""" +
            """"spots":[{"r":[0,0,100,100],"ops":[["msg","かぎがかかっている"]]}]}},""" +
            """"items":{"old":{"img":"it.old"},"new":{"img":"it.new","name":"メモ","desc":["裏に何か書いてある"],"big":"itz.new"}},""" +
            """"puzzles":[],"mazes":{},"init":{"f":{},"i":{}},"imgs":{},"meta":{"title":"第2話","tagline":"tag"}}""",
    )
    val start = Rules.initialState(tiny, "main")
    val out = Rules.tap(tiny, start, "a", 50f, 50f, null, 1000)
    check(out?.fx?.msg == "かぎがかかっている", "a spot can show a line on the tapping device")
    check(out != null && Session.diff(start, out.state).keys == setOf("f:t0"), "the line is not part of the shared state")
    val old = tiny.items["old"]!!
    val nw = tiny.items["new"]!!
    check(old.name == "" && old.desc.isEmpty() && old.big == null, "an item of an older pack has no name, text or large picture")
    check(nw.name == "メモ" && nw.desc == listOf("裏に何か書いてある") && nw.big == "itz.new", "an item can carry a name, a text and a large picture")
    check(tiny.title == "第2話" && tiny.tagline == "tag", "a pack can carry its episode title")

    // the room's clock: a phone whose clock is 100 seconds behind the server counts in the server's time
    val rc = RoomClient(LocalTransport { (System.currentTimeMillis() / 1000).toInt() + 100 }, "")
    val j = rc.create("pid", "main", start)
    val sess = Session(tiny, rc, j.code, j.slot, j.snap)
    check(sess.clockOffset in 99..101, "a session counts in the server's time (offset ${sess.clockOffset})")
    sess.poll(null)
    check(sess.clockOffset in 99..101, "the offset follows each reply")

    // one connection for many requests: a new TLS connection to the server costs about three requests' time
    val ports = java.util.Collections.synchronizedList(ArrayList<Int>())
    val srv = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
    srv.createContext("/") { ex ->
        ports.add(ex.remoteAddress.port)
        ex.requestBody.readBytes()
        val fail = ex.requestURI.path == "/fail"
        val reply = (if (fail) "no" else """{"ok":true}""").toByteArray()
        ex.sendResponseHeaders(if (fail) 500 else 200, reply.size.toLong())
        ex.responseBody.use { it.write(reply) }
    }
    srv.start()
    try {
        val base = "http://127.0.0.1:${srv.address.port}/"
        val http = com.ksan.exitinterview.engine.HttpTransport(base)
        val replies = (1..3).map { http.post("""{"op":"get"}""") }
        check(replies.all { it == """{"ok":true}""" }, "the reply is read whole")
        check(ports.size == 3 && ports.toSet().size == 1, "three requests go over one connection (ports $ports)")
        val failed = try {
            com.ksan.exitinterview.engine.HttpTransport(base + "fail").post("{}")
            false
        } catch (e: java.io.IOException) {
            true
        }
        check(failed && http.post("{}") == """{"ok":true}""", "a failed request is an error and the next one still works")
    } finally {
        srv.stop(0)
    }

    // The app's own update (「更新を確認」 in the settings): versions, GitHub's releases/latest, and the file's SHA-256
    val n = Update::normalize
    check(n("v0.2.0") == "0.2.0" && n("0.2.0") == "0.2.0" && n(" V1.2 ") == "1.2" && n("0.2.0-beta") == "0.2.0", "a version tag is read with or without a v")
    check(n("latest") == null && n("") == null && n("v") == null, "a tag that is not a version is refused")
    val newer = Update::isNewer
    check(newer("0.2.0", "0.1.3") && newer("v0.1.10", "0.1.9") && newer("0.2.1", "0.2") && newer("1.0.0", "0.9.9"), "a later version is newer")
    check(!newer("0.1.3", "0.1.3") && !newer("v0.2", "0.2.0") && !newer("0.1.3", "0.2.0"), "the same or an earlier version is not")
    check(!newer("abc", "0.1.0") && !newer("0.2.0", "") && !newer("", ""), "an unreadable version is never newer")
    val digest = "30242478ff74c9a83edeb5202d49cf6852eab9080b3f22ac1b167ec97b95557a"
    val apkUrl = "https://github.com/Ksan1333/ExitInterview/releases/download/v0.2.0/ExitInterview-0.2.0.apk"
    fun release(tag: String, assets: String) =
        """{"tag_name":"$tag","name":"Exit Interview 0.2.0","draft":false,"prerelease":false,"body":"変更\r\n- 第2話 \"x\"","assets":[$assets]}"""
    val notes = """{"name":"notes.txt","size":10,"browser_download_url":"https://github.com/x/notes.txt"}"""
    val apk = """{"name":"ExitInterview-0.2.0.apk","size":8763254,"digest":"sha256:$digest","content_type":"application/vnd.android.package-archive","browser_download_url":"$apkUrl"}"""
    val r = Update.parseLatest(release("v0.2.0", "$notes,$apk"))
    check(r != null && r.version == "0.2.0" && r.apkName == "ExitInterview-0.2.0.apk" && r.apkUrl == apkUrl && r.size == 8763254L && r.sha256 == digest,
        "the latest release gives its version, its APK, the APK's size and SHA-256")
    check(Update.parseLatest(release("v0.2.0", apk.replace("sha256:$digest", "SHA256:" + digest.uppercase())))?.sha256 == digest, "the SHA-256 is read in either case")
    check(Update.parseLatest(release("v0.2.0", apk.replace("sha256:$digest", "sha1:abc")))?.sha256 == null &&
        Update.parseLatest(release("v0.2.0", apk.replace(""""digest":"sha256:$digest",""", "")))?.sha256 == null, "a missing or other digest is left out")
    check(Update.parseLatest(release("v0.2.0", notes)) == null && Update.parseLatest(release("v0.2.0", "")) == null, "a release without an APK gives nothing")
    check(Update.parseLatest(release("latest", apk)) == null, "a release whose tag is not a version gives nothing")
    check(Update.parseLatest(release("v0.2.0", apk).replace(""""prerelease":false""", """"prerelease":true""")) == null &&
        Update.parseLatest(release("v0.2.0", apk).replace(""""draft":false""", """"draft":true""")) == null, "drafts and pre-releases are skipped")
    check(Update.parseLatest(release("v0.2.0", apk.replace(apkUrl, "http://example.com/a.apk"))) == null, "an APK that is not on https is refused")
    val notJson = try {
        Update.parseLatest("<html>rate limited</html>")
        false
    } catch (e: Exception) {
        true
    }
    check(notJson, "a reply that is not JSON is an error")
    check(Update.sha256("abc".toByteArray()) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", "SHA-256 of bytes is lower-case hex")
    val tmp = java.io.File.createTempFile("update-check", ".apk")
    try {
        tmp.writeBytes(ByteArray(200_000) { (it % 251).toByte() })
        check(Update.sha256(tmp) == Update.sha256(tmp.readBytes()), "SHA-256 of a file read in pieces equals that of its bytes")
    } finally {
        tmp.delete()
    }
    check(Update.failedNote(null).contains("インターネット") && Update.failedNote(403).contains("多すぎ") && Update.failedNote(429).contains("多すぎ"),
        "a failed check says whether it is the connection or too many questions to GitHub")
    check(Update.failedNote(502).contains("HTTP 502") && !Update.failedNote(502).contains("インターネット"), "another error from GitHub is not blamed on the connection")

    println(if (fails == 0) "ALL OK" else "$fails FAILED")
    exitProcess(if (fails == 0) 0 else 1)
}
