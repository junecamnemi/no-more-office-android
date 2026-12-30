package kr.nmo

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.*
import android.widget.*
import androidx.core.content.FileProvider
import lib.toolkit.base.managers.utils.EditorsContract as EC
import java.io.*
import java.util.zip.ZipFile
import java.util.Locale

class Home: AppCompatActivity() {
    private val dir by lazy { File(filesDir,"library").apply {mkdirs()} }
    private val types=mapOf("docx" to EC.EDITOR_DOCUMENTS,"xlsx" to EC.EDITOR_CELLS,"pptx" to EC.EDITOR_SLIDES,"pdf" to EC.PDF,"hwpx" to EC.EDITOR_DOCUMENTS,"hwp" to EC.EDITOR_DOCUMENTS)
    private var export:File?=null
    private val p by lazy { Palette(this) }
    private val ink get()=p.ink
    private val teal get()=p.teal
    private fun d(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun box(c:Int)=GradientDrawable().apply{cornerRadius=d(14).toFloat();setColor(c)}
    private fun label(s:String,size:Int,c:Int=p.ink)=TextView(this).apply {
        text=s;textSize=size.toFloat();setTextColor(c);gravity=Gravity.CENTER_VERTICAL
        setPadding(d(14),d(12),d(14),d(12))
        if(size>=18) typeface=Typeface.DEFAULT_BOLD
    }
    private fun alert(s:String)=AlertDialog.Builder(this).setMessage(s).setPositiveButton("확인",null).show()
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        Palette.bars(this,window)
        export=state?.getString("export")?.let{File(it)}
        if(state==null && intent.action==Intent.ACTION_VIEW) intent.data?.let { receive(it) }
    }
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putString("export",export?.path)}
    override fun onResume(){super.onResume();Drive.onChange={showList()};showList();Drive.retry(this)}
    override fun onPause(){Drive.onChange=null;super.onPause()}
    private fun showList(){
        val sc=ScrollView(this).apply{
            setBackgroundColor(p.page)
            setOnApplyWindowInsetsListener{v,i->v.setPadding(0,i.systemWindowInsetTop,0,i.systemWindowInsetBottom);i}
        }
        val col=LinearLayout(this).apply{orientation=1;setPadding(d(16),d(18),d(16),d(24))}
        sc.addView(col)
        col.addView(LinearLayout(this).apply{
            gravity=Gravity.CENTER_VERTICAL
            addView(label("No More Office",28),LinearLayout.LayoutParams(0,-2,1f))
            addView(label("설정",16,teal).apply{typeface=Typeface.DEFAULT_BOLD;setOnClickListener{startActivity(Intent(this@Home,Settings::class.java))}})
        })
        col.addView(label("이 기기에 사본을 저장합니다. 원본은 유지됩니다."+if(Prefs.driveSave(this))" 드라이브에서 연 문서는 원본에도 저장합니다." else "",14))
        val actions=LinearLayout(this)
        fun button(s:String,c:Int,f:()->Unit){
            actions.addView(label(s,16,Color.WHITE).apply{
                gravity=Gravity.CENTER;background=box(c);setOnClickListener{f()}
            },LinearLayout.LayoutParams(0,d(52),1f).apply{setMargins(d(4),d(6),d(4),d(6))})
        }
        button("파일 열기",p.button1){ startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).apply{
            Drive.last(this@Home)?.let{putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,it)}
        },1) }
        button("＋ 새 문서",p.button2){
            AlertDialog.Builder(this).setTitle("새 문서").setItems(arrayOf("문서","스프레드시트","프레젠테이션")){_,i->
                val ext=listOf("docx","xlsx","pptx")[i]
                val file=unique("새 문서."+ext)
                val asset=if(i==0)"empty.docx" else "empty-en."+ext
                assets.open("templates/"+asset).use{input->file.outputStream().use{input.copyTo(it)}}
                edit(file)
            }.show()
        }
        col.addView(actions)
        File(filesDir,"drafts").listFiles().orEmpty().filter{!it.name.endsWith(".pending")}.forEach{draft->
            col.addView(label("임시 저장본 복구 · "+draft.name,16,teal).apply {
                background=box(p.mint)
                setOnClickListener{
                    AlertDialog.Builder(this@Home).setMessage("임시 저장한 내용을 새 사본으로 열까요?").setPositiveButton("복구"){_,_->
                        val name=if(draft.extension.lowercase() in listOf("hwpx","hwp")) draft.nameWithoutExtension+".docx" else draft.name
                        val f=unique("복구_"+name)
                        runCatching{Storage.replace(draft,f)}.onSuccess{draft.delete();edit(f)}.onFailure{alert("복구할 공간이 부족하거나 파일을 읽을 수 없습니다.")}
                    }.setNegativeButton("취소",null).show()
                }
            })
        }
        col.addView(label("최근 문서",20))
        val files=dir.listFiles().orEmpty().filter{it.isFile&&it.extension.lowercase() in types}.sortedByDescending{it.lastModified()}
        if(files.isEmpty())col.addView(label("문서를 열면 이곳에 표시됩니다.",15))
        files.forEach{file->
            val row=LinearLayout(this).apply{background=box(p.card);gravity=Gravity.CENTER_VERTICAL;setOnClickListener{edit(file)};setOnLongClickListener{options(file);true}}
            row.addView(label(file.extension.uppercase(),12,teal).apply{typeface=Typeface.DEFAULT_BOLD})
            val state=Drive.state(this,file.name)
            row.addView(LinearLayout(this).apply{
                orientation=1;setPadding(0,d(16),0,d(16))
                addView(label(file.name,16).apply{maxLines=2;setPadding(0,0,0,0)})
                if(state!=null)addView(label(state.text,12,if(state==Drive.State.DONE)teal else p.warn).apply{setPadding(0,d(4),0,0)})
            },LinearLayout.LayoutParams(0,-2,1f))
            row.addView(label("⋮",24).apply{contentDescription=file.name+" 메뉴";gravity=Gravity.CENTER;setOnClickListener{options(file)}},d(52),d(60))
            col.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=d(8)})
        }
        col.addView(label("오픈소스 라이선스",13,teal).apply{setOnClickListener{Licenses.show(this@Home)}})
        setContentView(sc)
    }
    private fun unique(name:String):File {
        val f=File(dir,name);var n=1;var dst=f
        while(dst.exists())dst=File(dir,f.nameWithoutExtension+" ("+(++n)+")."+f.extension)
        return dst
    }
    private fun edit(f:File){
        val cls=types[f.extension.lowercase()]?:return
        f.setLastModified(System.currentTimeMillis())
        startActivityForResult(Intent().setClassName(this,cls).setData(Uri.fromFile(f)),3)
    }
    private fun options(f:File){
        AlertDialog.Builder(this).setTitle(f.name).setItems((listOf("공유","다른 이름으로 저장")+if(Drive.state(this,f.name)!=null)listOf("드라이브 원본에 덮어쓰기","드라이브 원본으로 되돌리기","드라이브 연결 끊기") else emptyList()).toTypedArray()){_,i->
            if(i==0){Share.open(this,f);return@setItems}
            if(i==2){ask("드라이브 원본을 이 기기의 내용으로 바꿀까요?","덮어쓰기"){Drive.push(this,f.name,true)};return@setItems}
            if(i==3){ask("이 기기에서 고친 내용을 버리고 드라이브 원본을 다시 받을까요?","되돌리기"){Drive.pull(this,f.name){ok->if(!isFinishing&&!isDestroyed){showList();if(!ok)alert("드라이브에서 받지 못했습니다. 이 기기의 사본은 그대로입니다.")}}};return@setItems}
            if(i==4){Drive.disconnect(this,f.name);showList();return@setItems}
            val uri=FileProvider.getUriForFile(this,packageName+".asc.provider",f)
            val mime=contentResolver.getType(uri)?:"application/octet-stream"
            export=f
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,f.name),2)
        }.show()
    }
    private fun ask(s:String,ok:String,f:()->Unit)=AlertDialog.Builder(this).setMessage(s).setPositiveButton(ok){_,_->f()}.setNegativeButton("취소",null).show()
    private fun receive(uri:Uri){
        if(uri.scheme!="content")return
        Thread {
            val result=runCatching {
                val n=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:uri.lastPathSegment.orEmpty()
                val same=if(Drive.isDrive(uri))Drive.same(this,uri) else null
                val f=same?.let{File(dir,it)}?:unique(n.substringAfterLast('/').takeLast(130))
                check(f.extension.lowercase() in types){"지원하지 않는 파일 형식입니다."}
                val tmp=File.createTempFile("import",".tmp",dir)
                try{
                    contentResolver.openInputStream(uri)!!.use{input->tmp.outputStream().use{out->
                        val buf=ByteArray(65536);var total=0L
                        while(true){val count=input.read(buf);if(count<0)break;total+=count
                            check(total<=128L*1024*1024){"128 MB를 초과하는 문서는 열 수 없습니다."}
                            out.write(buf,0,count)}
                    }}
                    // 암호를 건 워드·엑셀·파워포인트는 묶음이 아니라 암호 상자(OLE)로 온다. 편집기가 암호를 묻는다.
                    val locked=f.extension.lowercase() in listOf("docx","xlsx","pptx") && tmp.inputStream().use{i->
                        val head=ByteArray(8);i.read(head)==8 && head.contentEquals(byteArrayOf(0xD0.toByte(),0xCF.toByte(),0x11,0xE0.toByte(),0xA1.toByte(),0xB1.toByte(),0x1A,0xE1.toByte()))}
                    if(!locked && f.extension.lowercase() !in listOf("pdf","hwp")){
                        ZipFile(tmp).use{z->check(z.size() in 1..20000 && z.entries().asSequence().sumOf{it.size}<=384L*1024*1024){"압축을 푼 문서가 너무 큽니다."}}
                    }
                    if(same!=null)Storage.replace(tmp,f) else check(tmp.renameTo(f))
                    if(Drive.isDrive(uri) && !Drive.connect(this,f.name,uri,f))runOnUiThread{Toast.makeText(this,"드라이브 원본에 쓸 수 없는 문서입니다. 이 기기의 사본만 바뀝니다.",Toast.LENGTH_LONG).show()}
                    f
                }finally{tmp.delete()}
            }
            runOnUiThread{if(!isFinishing && !isDestroyed)result.onSuccess{showList();edit(it)}.onFailure{alert(if(it is IllegalStateException)it.message.orEmpty() else "파일이 손상되었거나 읽을 수 없습니다. 파일과 접근 권한을 확인하세요.")}}
        }.start()
    }
    override fun onActivityResult(code:Int,status:Int,data:Intent?){
        super.onActivityResult(code,status,data)
        if(code==3 && status==EC.RESULT_FAILED_OPEN){alert("이 문서를 열 수 없습니다. 형식이나 파일 손상을 확인하세요.");return}
        if(status!=RESULT_OK)return
        val uri=data?.data?:return
        if(code==1)receive(uri)
        if(code==2)runCatching{
            contentResolver.openOutputStream(uri,"wt")!!.use{out->export!!.inputStream().use{it.copyTo(out)}}
            // 새로 만든 문서를 드라이브에 저장하면 그때부터 이어진다
            if(Drive.isDrive(uri) && Drive.link(this,export!!.name)==null)Drive.connect(this,export!!.name,uri,export!!)
            showList()
        }.onSuccess{Toast.makeText(this,"저장했습니다",Toast.LENGTH_LONG).show()}.onFailure{alert("저장하지 못했습니다. 앱 안의 사본은 유지됩니다.")}
    }
}
