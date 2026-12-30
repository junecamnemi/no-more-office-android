package kr.nmo

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** 저장된 파일을 시스템 공유 창에 넘긴다. 보낼 곳은 사용자가 고른다. 앱은 서버나 계정을 쓰지 않는다. */
object Share {
    private const val OOXML = "application/vnd.openxmlformats-officedocument."
    private val TYPES = mapOf(
        "docx" to OOXML + "wordprocessingml.document", "xlsx" to OOXML + "spreadsheetml.sheet", "pptx" to OOXML + "presentationml.presentation",
        "pdf" to "application/pdf", "hwp" to "application/x-hwp", "hwpx" to "application/vnd.hancom.hwpx"
    )

    fun type(file: File) = TYPES[file.extension.lowercase()] ?: "application/octet-stream"

    fun open(activity: Activity, file: File) {
        val uri = FileProvider.getUriForFile(activity, activity.packageName + ".asc.provider", file)
        val send = Intent(Intent.ACTION_SEND).setType(type(file))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TITLE, file.name)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, uri)
        activity.startActivity(Intent.createChooser(send, "공유"))
    }
}
