package com.autoscan

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

/** One screen: server URL + token, then Save. Photos taken after that are uploaded automatically. */
class MainActivity : Activity() {
    private val permission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = prefs(this)
        val url = EditText(this).apply {
            hint = "http://192.168.0.10:8000"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(p.getString("url", ""))
        }
        val token = EditText(this).apply {
            hint = "token"
            setText(p.getString("token", ""))
        }
        val save = Button(this).apply {
            text = "저장하고 시작"
            setOnClickListener {
                p.edit()
                    .putString("url", url.text.toString().trim())
                    .putString("token", token.text.toString().trim())
                    .apply()
                start()
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(url)
            addView(token)
            addView(save)
        })
    }

    private fun start() {
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(permission), 1)
            return
        }
        Uploader.initBaseline(this)
        PhotoJob.schedule(this)
        Toast.makeText(this, "시작됨: 지금부터 찍는 사진을 업로드합니다", Toast.LENGTH_LONG).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) start()
        else Toast.makeText(this, "사진 접근 권한이 필요합니다 (\"모두 허용\")", Toast.LENGTH_LONG).show()
    }
}
