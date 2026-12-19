package com.quickshare.app.ui

import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.quickshare.app.databinding.ActivityAppsPickerBinding
import com.quickshare.app.model.AppInfoItem
import com.quickshare.app.model.SharedFileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AppsPickerActivity : AppCompatActivity() {
    private lateinit var b: ActivityAppsPickerBinding
    private var allApps = listOf<AppInfoItem>()
    private lateinit var adapter: AppAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityAppsPickerBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = AppAdapter(emptyList())
        b.rvApps.layoutManager = LinearLayoutManager(this)
        b.rvApps.adapter = adapter

        b.btnCloseApps.setOnClickListener { finish() }

        b.etSearchApps.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim()?.lowercase() ?: ""
                adapter.update(if (q.isEmpty()) allApps else allApps.filter { it.label.lowercase().contains(q) })
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        b.btnConfirmApps.setOnClickListener {
            val selected = allApps.filter { it.selected }
            if (selected.isEmpty()) {
                Toast.makeText(this, "حدد تطبيقاً واحداً على الأقل", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            selected.forEach { app ->
                val f = File(app.apkPath)
                MainActivity.pendingFiles.add(
                    SharedFileItem(
                        uri = Uri.fromFile(f),
                        name = "${app.label.replace(" ", "_")}.apk",
                        size = f.length(),
                        mimeType = "application/vnd.android.package-archive"
                    )
                )
            }
            setResult(RESULT_OK)
            finish()
        }

        lifecycleScope.launch {
            allApps = withContext(Dispatchers.IO) {
                val pm = packageManager
                pm.getInstalledApplications(0)
                    .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                    .mapNotNull { info ->
                        val src = info.sourceDir ?: return@mapNotNull null
                        val f = File(src)
                        if (!f.exists()) return@mapNotNull null
                        AppInfoItem(
                            label = pm.getApplicationLabel(info).toString(),
                            packageName = info.packageName,
                            apkPath = src,
                            size = f.length(),
                            icon = pm.getApplicationIcon(info)
                        )
                    }
                    .sortedBy { it.label.lowercase() }
            }
            adapter.update(allApps)
        }
    }
}
