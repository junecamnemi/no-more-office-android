package kr.nmo

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract.Document as D
import android.util.Log
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * 구글 드라이브에서 연 문서를 원본과 이어 둔다. 계정과 통신은 휴대폰의 드라이브 앱이 맡고(시스템 파일창),
 * 이 앱에는 인터넷 권한이 없다. 앱 안의 사본에 먼저 저장하고, 그다음 드라이브 원본에 쓴다.
 */
object Drive {
    const val PACKAGE="com.google.android.apps.docs"
    enum class State(val text:String){DONE("드라이브에 저장됨"),WAIT("드라이브 저장 대기"),CONFLICT("드라이브 원본이 바뀜"),LOST("드라이브 연결 끊김")}
    var onChange:(()->Unit)?=null
    private val worker=Executors.newSingleThreadExecutor()
    private val main=Handler(Looper.getMainLooper())
    private const val RW=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private fun prefs(c:Context)=c.getSharedPreferences("nmo.drive",Context.MODE_PRIVATE)
    private fun library(c:Context,name:String)=File(File(c.filesDir,"library"),name)

    fun isDrive(uri:Uri)=uri.authority.orEmpty().startsWith("$PACKAGE.storage")
    fun installed(c:Context)=runCatching{c.packageManager.getPackageInfo(PACKAGE,0)}.isSuccess
    fun link(c:Context,name:String):JSONObject?=prefs(c).getString(name,null)?.let{runCatching{JSONObject(it)}.getOrNull()}
    fun names(c:Context)=prefs(c).all.keys.sorted()
    fun state(c:Context,name:String)=link(c,name)?.let{l->State.entries.find{it.name==l.optString("state")}}
    /** 마지막으로 쓴 드라이브 문서. 파일창을 그 자리에서 연다. */
    fun last(c:Context):Uri?=names(c).mapNotNull{link(c,it)}.maxByOrNull{it.optLong("at")}?.getString("uri")?.let(Uri::parse)

    /** 이미 이어 둔 문서를 다시 열 때 쓸 이름. 이 기기에서 고친 것이 원본에 다 들어가 있을 때만: 아니면 새 사본으로 연다. */
    fun same(c:Context,uri:Uri):String?=names(c).find{n->
        val l=link(c,n)
        l?.optString("uri")==uri.toString() && state(c,n)==State.DONE && !Storage.draft(c,n).exists() &&
            library(c,n).let{it.isFile && hash(it.inputStream())==l.optString("hash")}
    }

    /** 이어졌으면 true. 읽기만 되는 문서면 false: 사본만 고친다. */
    fun connect(c:Context,name:String,uri:Uri,file:File):Boolean{
        if(!isDrive(uri))return false
        val info=info(c,uri)
        if(info==null || (info.flags and D.FLAG_SUPPORTS_WRITE)==0)return false
        if(runCatching{c.contentResolver.takePersistableUriPermission(uri,RW)}.isFailure)return false
        put(c,name,JSONObject().put("uri",uri.toString()).put("hash",hash(file.inputStream())).put("size",info.size).put("time",info.time),State.DONE)
        return true
    }
    fun disconnect(c:Context,name:String){
        val uri=link(c,name)?.getString("uri")?:return
        prefs(c).edit().remove(name).apply()
        if(names(c).none{link(c,it)?.optString("uri")==uri})runCatching{c.contentResolver.releasePersistableUriPermission(Uri.parse(uri),RW)}
    }

    /** 앱 안에 저장한 뒤 부른다. [force] 면 그사이 바뀐 원본도 덮어쓴다. */
    fun push(c:Context,name:String,force:Boolean=false){
        val app=c.applicationContext
        if(link(app,name)==null || (!force && !Prefs.driveSave(app)))return
        worker.execute{
            val link=link(app,name)?:return@execute
            val before=state(app,name)
            val now=try{write(app,name,link,force)}catch(e:Exception){
                Log.w("NMO","drive write failed",e)
                if(granted(app,link))State.WAIT else State.LOST
            }?:return@execute
            // 저장하는 동안 사용자가 연결을 끊었으면 되살리지 않는다
            if(link(app,name)==null)return@execute
            put(app,name,link,now)
            Log.i("NMO","drive $now")
            main.post{
                if(now==State.DONE || now!=before)Toast.makeText(app,when(now){
                    State.DONE->"드라이브에도 저장했습니다"
                    State.WAIT->"드라이브에 아직 저장하지 못했습니다. 앱 안에는 저장되어 있고, 목록을 열 때 다시 시도합니다."
                    State.CONFLICT->"드라이브 원본이 그사이 바뀌어 덮어쓰지 않았습니다. 목록의 ⋮ 에서 고르세요."
                    State.LOST->"드라이브 연결이 끊겼습니다. 앱 안에는 저장되어 있습니다."
                },Toast.LENGTH_LONG).show()
                onChange?.invoke()
            }
        }
    }
    /** 저장하지 못한 것을 다시 보낸다 */
    fun retry(c:Context)=names(c).filter{state(c,it)==State.WAIT}.forEach{push(c,it)}

    /** 드라이브 원본을 앱 안의 사본으로 다시 받는다 */
    fun pull(c:Context,name:String,done:(Boolean)->Unit){
        val app=c.applicationContext
        worker.execute{
            val ok=runCatching{
                val link=link(app,name)!!
                val uri=Uri.parse(link.getString("uri"))
                val tmp=File.createTempFile("drive",".tmp",app.cacheDir)
                try{
                    val info=info(app,uri)
                    app.contentResolver.openInputStream(uri)!!.use{i->tmp.outputStream().use{i.copyTo(it)}}
                    Storage.replace(tmp,library(app,name))
                    Storage.draft(app,name).delete()
                    put(app,name,link.put("hash",hash(tmp.inputStream())).put("size",info?.size?:-1L).put("time",info?.time?:0L),State.DONE)
                }finally{tmp.delete()}
            }.onFailure{Log.w("NMO","drive read failed",it)}.isSuccess
            main.post{done(ok)}
        }
    }

    // null: 바뀐 것이 없어 할 일이 없다
    private fun write(c:Context,name:String,link:JSONObject,force:Boolean):State?{
        val uri=Uri.parse(link.getString("uri"))
        val bytes=library(c,name).readBytes()
        val mine=hash(bytes.inputStream())
        if(!force && mine==link.getString("hash") && state(c,name)==State.DONE)return null
        val info=info(c,uri)?:return if(granted(c,link))State.WAIT else State.LOST
        // 크기나 고친 때가 다를 때만 내용을 읽어 비교한다. 드라이브는 올린 뒤에 고친 때를 바꾸기도 한다
        if(!force && (info.size!=link.optLong("size") || info.time!=link.optLong("time"))){
            val there=hash(c.contentResolver.openInputStream(uri)!!)
            if(there!=link.getString("hash") && there!=mine)return State.CONFLICT
        }
        c.contentResolver.openOutputStream(uri,"wt")!!.use{it.write(bytes)}
        // 쓴 것이 그대로 읽히는지 본다. 드라이브 앱이 늦게 반영할 수 있어 잠시 기다린다
        repeat(5){
            if(runCatching{hash(c.contentResolver.openInputStream(uri)!!)}.getOrNull()==mine){
                val after=info(c,uri)
                link.put("hash",mine).put("size",after?.size?:-1L).put("time",after?.time?:0L)
                return State.DONE
            }
            Thread.sleep(1000)
        }
        return State.WAIT
    }
    private fun granted(c:Context,link:JSONObject)=c.contentResolver.persistedUriPermissions.any{it.uri.toString()==link.getString("uri") && it.isWritePermission}
    private fun put(c:Context,name:String,link:JSONObject,state:State)=
        prefs(c).edit().putString(name,link.put("state",state.name).put("at",System.currentTimeMillis()).toString()).apply()
    private class Info(val flags:Int,val size:Long,val time:Long)
    private fun info(c:Context,uri:Uri):Info?=runCatching{
        c.contentResolver.query(uri,arrayOf(D.COLUMN_FLAGS,D.COLUMN_SIZE,D.COLUMN_LAST_MODIFIED),null,null,null)?.use{q->
            // 달라고 한 순서를 지키지 않는 제공 앱이 있어 이름으로 찾는다
            fun value(name:String,none:Long)=q.getColumnIndex(name).let{i->if(i<0||q.isNull(i))none else q.getLong(i)}
            if(q.moveToFirst())Info(value(D.COLUMN_FLAGS,0).toInt(),value(D.COLUMN_SIZE,-1),value(D.COLUMN_LAST_MODIFIED,0)) else null
        }
    }.getOrNull()
    private fun hash(input:InputStream):String=input.use{i->
        val md=MessageDigest.getInstance("SHA-256")
        val buf=ByteArray(65536)
        while(true){val n=i.read(buf);if(n<0)break;md.update(buf,0,n)}
        md.digest().joinToString(""){"%02x".format(it)}
    }
}
