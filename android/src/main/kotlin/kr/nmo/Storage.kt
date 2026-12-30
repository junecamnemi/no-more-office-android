package kr.nmo

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import lib.editors.base.engine.EditorDocument
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.zip.ZipFile
import kotlin.math.abs

object Storage {
    fun draft(c:Context, name:String)=File(File(c.filesDir,"drafts").apply{mkdirs()},name)
    fun replace(src:File,dst:File){
        require(src.length()>0)
        val tmp=File.createTempFile("nmo",".pending",dst.parentFile)
        try {
            src.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it);it.fd.sync() } }
            check(tmp.length()==src.length())
            Files.move(tmp.toPath(),dst.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        } finally {tmp.delete()}
    }
    fun publish(c:Context,uri:Uri,src:File){
        val dst=File(requireNotNull(uri.path))
        require(uri.scheme=="file" && dst.canonicalFile.parentFile==File(c.filesDir,"library").canonicalFile)
        replace(src,dst)
        draft(c,dst.name).delete()
        Drive.push(c,dst.name)
    }
    fun copy(doc:EditorDocument,file:File,ext:String):Int{
        doc.execute("eoEngine.nmo.snapshot(true)")
        val code=try { doc.save(file.path,ext) } finally { doc.execute("eoEngine.nmo.snapshot(false)") }
        return if(code==0 && doc.isPdf && shifted(file)) MOVED else code
    }
    fun snapshot(c:Context,doc:EditorDocument,name:String){
        val ext=name.substringAfterLast('.').lowercase().let{if(it=="hwpx"||it=="hwp")"docx" else it}
        val f=File.createTempFile("draft",".$ext",c.cacheDir)
        try{
            if(copy(doc,f,ext)==0){replace(f,draft(c,name));Log.i("NMO","draft committed $ext")}
        }finally{f.delete()}
    }
    /** 저장한 파일을 다시 열어 볼 수 있는지. 열 수 없으면 앱 안의 문서를 바꾸지 않는다. */
    fun sound(file:File,ext:String,pages:Int,encrypted:Boolean,original:File):Boolean=when{
        file.length()==0L->false
        encrypted->true
        ext=="pdf"->{
            fun count(f:File)=runCatching{ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY).use{PdfRenderer(it).use{r->r.pageCount}}}.getOrNull()
            val n=count(file)
            // 시스템이 원본도 못 여는 PDF 는 이 방법으로 판정할 수 없다
            if(n==null)count(original)==null else n==pages
        }
        ext in MAIN->runCatching{ZipFile(file).use{z->z.getEntry("[Content_Types].xml")!=null && z.getEntry(MAIN.getValue(ext))!=null}}.getOrDefault(false)
        else->true
    }
    /** 넣은 것이 밀린 자리에 저장되는 PDF 쪽을 고쳤다 */
    const val MOVED=-706
    /** 고친 PDF 쪽 가운데 잘라냈거나(CropBox) 시작점이 0 이 아닌 쪽이 있는지. 엔진은 그런 쪽에 넣은 것을 밀린 자리에 쓴다.
     *  고친 쪽의 사전은 저장본 끝에 글자 그대로 덧붙는다. 읽지 못하면 있다고 본다.
     *  [turned] 면 돌려 저장된 쪽(/Rotate)도 센다: 암호 PDF 를 여는 단순 화면은 돌린 쪽의 자리를 바꿔 적지 못한다. */
    fun shifted(file:File,turned:Boolean=false):Boolean=runCatching{
        val tail=added(file)
        var at=0
        while(true){
            val m=tail.indexOf("/Type /Page",at)
            if(m<0)return@runCatching false
            at=m+11
            if(tail.getOrNull(at)=='s')continue
            val page=tail.substring(tail.lastIndexOf(" obj",m).coerceAtLeast(0),tail.indexOf("endobj",m))
            if(turned && Regex("/Rotate\\s+(-?\\d+)").find(page)?.let{it.groupValues[1].toInt()%360!=0}==true)return@runCatching true
            val media=box(page,"MediaBox")
            if(media==null||abs(media[0])>.5||abs(media[1])>.5)return@runCatching true
            if("/CropBox" in page){
                val crop=box(page,"CropBox")
                if(crop==null||abs(crop[0]-media[0])>.5||abs(crop[3]-media[3])>.5)return@runCatching true
            }
        }
        @Suppress("UNREACHABLE_CODE") false
    }.getOrDefault(true)
    private fun box(page:String,name:String):List<Double>?=
        Regex("/$name\\s*\\[\\s*([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s*]").find(page)?.groupValues?.drop(1)?.map{it.toDouble()}
            ?.let{(a,b,c,d)->listOf(minOf(a,c),minOf(b,d),maxOf(a,c),maxOf(b,d))}
    /** 저장하며 덧붙은 부분(끝에서 두 번째 %%EOF 뒤). 새로 쓴 파일이면 전체. */
    private fun added(file:File):String=RandomAccessFile(file,"r").use{f->
        var size=minOf(f.length(),1L shl 20)
        while(true){
            val bytes=ByteArray(size.toInt())
            f.seek(f.length()-size);f.readFully(bytes)
            val text=String(bytes,Charsets.ISO_8859_1)
            val last=text.lastIndexOf("%%EOF")
            val before=if(last>0)text.lastIndexOf("%%EOF",last-1) else -1
            if(before>=0)return@use text.substring(before)
            if(size==f.length())return@use text
            size=minOf(f.length(),size*4)
        }
        @Suppress("UNREACHABLE_CODE") ""
    }
    private val MAIN=mapOf("docx" to "word/document.xml","xlsx" to "xl/workbook.xml","pptx" to "ppt/presentation.xml")
}
