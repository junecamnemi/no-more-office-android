package lib.editors.base.engine

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * The network side of co-editing through a Document Server: the socket.io connection sdkjs in the
 * engine talks through (EditorDocument.coTakeOutbox, coReceive), and downloads of the files the
 * server converted, which sdkjs would load over the web. The server's events come to [onEvent]
 * in their order, on the connection's thread; [Event.file] was downloaded for the event first.
 *
 * The connection reconnects as the web editors' does, with sdkjs' settings; sdkjs then
 * authenticates again and catches up.
 */
class CoEditingConnection(
    /** The configuration's documentServerUrl. */
    serverUrl: String,
    private val documentKey: String,
    private val downloadDir: File,
    /** The engine's images directory (EditorDocument.imagesDirectory), for the document's pictures. */
    private val imagesDir: File,
    private val onEvent: (Event) -> Unit
) {

    /**
     * A socket event with its arguments (JSON array), and a file to pass to the engine before it;
     * or a picture downloaded into the images directory ([image], for EditorDocument.coImageLoaded).
     */
    class Event(val name: String, val args: String, val file: Pair<String, String>? = null, val image: String? = null)


    fun handle(outbox:String) = Unit
    fun disconnect() = Unit
    fun close() = Unit
    fun upload(file:File,contentType:String,documentId:String,token:String):JSONObject? = null
}
