package com.ram.orais

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

class GalleryActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var folder: File
    private lateinit var adapter: GalleryAdapter
    private var files = listOf<File>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gallery)

        val path = intent.getStringExtra("folder") ?: return
        folder = File(path)

        recyclerView = findViewById(R.id.recyclerView)

        setSupportActionBar(findViewById(R.id.topAppBar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        loadFiles()

        adapter = GalleryAdapter(files) { file ->
            val intent = Intent(this, ViewMediaActivity::class.java)
            intent.putExtra("folderPath", folder.absolutePath)
            intent.putExtra("filePath", file.absolutePath)
            viewMediaLauncher.launch(intent)
        }
        recyclerView.adapter = adapter
        recyclerView.layoutManager = GridLayoutManager(this, 3)

        updateEmptyView()
    }

    private val viewMediaLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        loadFiles()
        adapter.updateFiles(files)
        updateEmptyView()
    }

    private fun loadFiles() {
        files = if (folder.exists()) {
            folder.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        } else {
            emptyList()
        }
    }

    private fun updateEmptyView() {
        findViewById<TextView>(R.id.emptyText).visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.gallery_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_sort -> { showSortDialog(); true }
            android.R.id.home -> { finish(); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showSortDialog() {
        val options = arrayOf("Date (Newest First)", "Date (Oldest First)", "Name (A-Z)", "Name (Z-A)")
        MaterialAlertDialogBuilder(this)
            .setTitle("Sort by")
            .setItems(options) { _, which ->
                files = when (which) {
                    0 -> files.sortedByDescending { it.lastModified() }
                    1 -> files.sortedBy { it.lastModified() }
                    2 -> files.sortedBy { it.nameWithoutExtension }
                    3 -> files.sortedByDescending { it.nameWithoutExtension }
                    else -> files
                }
                adapter.updateFiles(files)
            }
            .show()
    }
}