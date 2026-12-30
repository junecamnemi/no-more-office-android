package kr.nmo

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class Settings: AppCompatActivity() {
    private lateinit var p:Palette
    private lateinit var col:LinearLayout
    private fun d(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(state:Bundle?){super.onCreate(state);Palette.bars(this,window)}
    override fun onResume(){super.onResume();Drive.onChange={show()};show()}
    override fun onPause(){Drive.onChange=null;super.onPause()}

    private fun text(s:String,size:Int,c:Int=p.ink,bold:Boolean=false)=TextView(this).apply{
        text=s;textSize=size.toFloat();setTextColor(c);if(bold)typeface=Typeface.DEFAULT_BOLD
    }
    private fun head(s:String)=col.addView(text(s,14,p.teal,true).apply{setPadding(d(6),d(20),d(6),d(8))})
    private fun row(title:String,sub:String?,end:View?=null,click:(()->Unit)?){
        val row=LinearLayout(this).apply{
            gravity=Gravity.CENTER_VERTICAL;minimumHeight=d(60);setPadding(d(16),d(10),d(16),d(10))
            background=GradientDrawable().apply{cornerRadius=d(14).toFloat();setColor(p.card)}
            if(click!=null)setOnClickListener{click()}
        }
        row.addView(LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            addView(text(title,16))
            if(sub!=null)addView(text(sub,13).apply{alpha=.72f;setPadding(0,d(3),0,0)})
        },LinearLayout.LayoutParams(0,-2,1f))
        if(end!=null)row.addView(end)
        col.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=d(8)})
    }
    private fun switch(title:String,sub:String,on:Boolean,set:(Boolean)->Unit){
        val s=SwitchCompat(this).apply{isChecked=on;contentDescription=title;setOnCheckedChangeListener{_,v->set(v)}}
        row(title,sub,s){s.toggle()}
    }
    private fun show(){
        if(isFinishing||isDestroyed)return
        p=Palette(this)
        col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(d(16),d(10),d(16),d(24))}
        col.addView(LinearLayout(this).apply{
            gravity=Gravity.CENTER_VERTICAL
            addView(text("←",26).apply{contentDescription="뒤로";gravity=Gravity.CENTER;setOnClickListener{finish()}},LinearLayout.LayoutParams(d(48),d(52)))
            addView(text("설정",24,bold=true))
        })
        head("화면")
        row("테마",Prefs.themes[Prefs.theme(this)].first+" · 문서 용지는 흰색으로 유지합니다"){
            AlertDialog.Builder(this).setTitle("테마").setSingleChoiceItems(Prefs.themes.map{it.first}.toTypedArray(),Prefs.theme(this)){box,i->
                box.dismiss();show0(i)
            }.setNegativeButton("취소",null).show()
        }
        head("편집")
        switch("맞춤법 검사","틀린 낱말에 빨간 줄을 긋습니다. 한국어·영어",Prefs.spell(this)){Prefs.setSpell(this,it)}
        head("구글 드라이브")
        val names=Drive.names(this)
        row("드라이브 앱",if(Drive.installed(this))"설치됨 · 드라이브 앱에 로그인한 내 계정을 그대로 씁니다" else "설치되어 있지 않습니다. 드라이브 앱을 설치하고 로그인하세요."){
            packageManager.getLaunchIntentForPackage(Drive.PACKAGE)?.let{startActivity(it)}
        }
        switch("드라이브 원본에도 저장","드라이브에서 연 문서를 저장하면 원본도 바꿉니다. 끄면 이 기기의 사본만 바꿉니다.",Prefs.driveSave(this)){Prefs.setDriveSave(this,it)}
        row("연결된 문서 ${names.size}개",if(names.isEmpty())"첫 화면의 파일 열기에서 드라이브를 고르면 연결됩니다" else "누르면 연결을 끊을 수 있습니다"){
            if(names.isNotEmpty()){
                val checked=BooleanArray(names.size)
                AlertDialog.Builder(this).setTitle("연결을 끊을 문서").setMultiChoiceItems(names.toTypedArray(),checked){_,i,v->checked[i]=v}
                    .setPositiveButton("연결 끊기"){_,_->names.filterIndexed{i,_->checked[i]}.forEach{Drive.disconnect(this,it)};show()}
                    .setNegativeButton("취소",null).show()
            }
        }
        head("정보")
        row("버전",packageManager.getPackageInfo(packageName,0).versionName,click=null)
        row("오픈소스 라이선스","Euro-Office · AGPLv3"){Licenses.show(this)}
        setContentView(ScrollView(this).apply{
            setBackgroundColor(p.page);addView(col)
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener{v,i->v.setPadding(0,i.systemWindowInsetTop,0,i.systemWindowInsetBottom);i}
        })
    }
    // 밝기가 바뀌면 화면이 새로 만들어지고, 그대로면 고른 이름만 다시 적는다
    private fun show0(theme:Int){Prefs.setTheme(this,theme);show()}
}

object Licenses {
    fun show(c:Activity){
        val pad=(16*c.resources.displayMetrics.density).toInt()
        val view=TextView(c).apply{setPadding(pad,pad,pad,pad);text=android.text.Html.fromHtml(c.assets.open("editors-licenses.html").bufferedReader().use{it.readText()},0);movementMethod=android.text.method.LinkMovementMethod.getInstance()}
        AlertDialog.Builder(c).setTitle("Euro-Office · AGPLv3").setView(ScrollView(c).apply{addView(view)}).setPositiveButton("닫기",null).show()
    }
}
