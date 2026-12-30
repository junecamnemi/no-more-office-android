package kr.nmo

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.Window
import androidx.appcompat.app.AppCompatDelegate as Night

class App: Application() {
    override fun onCreate(){super.onCreate();Prefs.applyTheme(this)}
}

object Prefs {
    val themes=listOf("시스템 설정 따름" to Night.MODE_NIGHT_FOLLOW_SYSTEM,"밝게" to Night.MODE_NIGHT_NO,"어둡게" to Night.MODE_NIGHT_YES)
    private fun app(c:Context)=c.getSharedPreferences("nmo",Context.MODE_PRIVATE)
    // 편집기가 읽는 이름과 같아야 한다(BaseEditorActivity 의 SPELLING_PREFERENCES)
    private fun spelling(c:Context)=c.getSharedPreferences("lib.editors.spelling",Context.MODE_PRIVATE)
    fun theme(c:Context)=app(c).getInt("theme",0).coerceIn(themes.indices)
    fun setTheme(c:Context,i:Int){app(c).edit().putInt("theme",i).apply();applyTheme(c)}
    fun applyTheme(c:Context)=Night.setDefaultNightMode(themes[theme(c)].second)
    fun spell(c:Context)=spelling(c).getBoolean("spell_check",false)
    fun setSpell(c:Context,on:Boolean)=spelling(c).edit().putBoolean("spell_check",on).apply()
    fun driveSave(c:Context)=app(c).getBoolean("drive_save",true)
    fun setDriveSave(c:Context,on:Boolean)=app(c).edit().putBoolean("drive_save",on).apply()
}

/** 목록·설정 화면의 색 */
class Palette(c:Context){
    val dark=isDark(c)
    val page=if(dark)Color.rgb(18,22,26) else Color.rgb(244,247,249)
    val card=if(dark)Color.rgb(32,38,44) else Color.WHITE
    val ink=if(dark)Color.rgb(226,234,240) else Color.rgb(16,48,75)
    val teal=if(dark)Color.rgb(96,212,198) else Color.rgb(0,106,99)
    val mint=if(dark)Color.rgb(20,58,54) else Color.rgb(217,246,238)
    val warn=if(dark)Color.rgb(242,184,181) else Color.rgb(179,38,30)
    // 흰 글자를 얹는 단추
    val button1=if(dark)Color.rgb(40,84,120) else Color.rgb(16,48,75)
    val button2=Color.rgb(0,106,99)
    companion object {
        fun isDark(c:Context)=(c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
        @Suppress("DEPRECATION")
        fun bars(c:Context,w:Window){
            w.decorView.systemUiVisibility=if(isDark(c))0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }
}
