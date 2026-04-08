package com.ram.orais

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlin.math.min

class ViewMediaActivity : AppCompatActivity() {

    private lateinit var viewPager: ViewPager2
    private lateinit var mediaAdapter: MediaViewerAdapter
    private var files = mutableListOf<File>()
    private var currentPosition = 0
    private var toggleMenuItem: MenuItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_view_media)

        val folderPath = intent.getStringExtra("folderPath") ?: return
        val clickedFilePath = intent.getStringExtra("filePath") ?: return
        val folder = File(folderPath)

        files = (folder.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()).toMutableList()
        currentPosition = files.indexOfFirst { it.absolutePath == clickedFilePath }

        viewPager = findViewById(R.id.viewPager)
        mediaAdapter = MediaViewerAdapter(files)
        viewPager.adapter = mediaAdapter
        viewPager.setCurrentItem(currentPosition, false)

        setSupportActionBar(findViewById(R.id.topAppBar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        updateTitle()

        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                currentPosition = position
                updateTitle()
                updateToggleVisibility()
            }
        })
    }

    private fun updateTitle() {
        if (files.isNotEmpty() && currentPosition < files.size) {
            title = files[currentPosition].name
        }
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.view_media_menu, menu)
        toggleMenuItem = menu?.findItem(R.id.action_toggle_boxes)
        updateToggleVisibility()
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_toggle_boxes -> { toggleBoxes(); true }
            R.id.action_rename -> { renameFile(); true }
            R.id.action_delete -> { deleteFile(); true }
            android.R.id.home -> { finish(); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun updateToggleVisibility() {
        if (files.isEmpty() || currentPosition >= files.size) {
            toggleMenuItem?.isVisible = false
            return
        }
        val currentFile = files[currentPosition]
        toggleMenuItem?.isVisible = getToggledFile(currentFile) != null
    }

    private fun getToggledFile(file: File): File? {
        val withBoxesSuffix = "_with_boxes"
        val extension = ".jpg"
        val isWithBoxes = file.name.contains(withBoxesSuffix)

        val baseName = if (isWithBoxes) {
            file.nameWithoutExtension.removeSuffix(withBoxesSuffix)
        } else {
            file.nameWithoutExtension
        }

        val toggledName = if (isWithBoxes) "$baseName$extension" else "$baseName$withBoxesSuffix$extension"
        return files.find { it.name == toggledName }
    }

    private fun toggleBoxes() {
        val toggledFile = getToggledFile(files[currentPosition])
        toggledFile?.let { file ->
            val newPosition = files.indexOf(file)
            if (newPosition != -1) {
                viewPager.setCurrentItem(newPosition, false)
            }
        }
    }

    private fun renameFile() {
        if (files.isEmpty() || currentPosition >= files.size) return

        val file = files[currentPosition]
        val builder = MaterialAlertDialogBuilder(this)
        builder.setTitle("Rename File")
        val input = android.widget.EditText(this)
        input.setText(file.nameWithoutExtension)
        builder.setView(input)
        builder.setPositiveButton("OK") { _, _ ->
            val newName = "${input.text.toString()}.${file.extension}"
            val newFile = File(file.parent, newName)
            if (file.renameTo(newFile)) {
                files[currentPosition] = newFile
                updateTitle()
                Toast.makeText(this, "Renamed successfully", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show()
            }
        }
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }

    private fun deleteFile() {
        if (files.isEmpty() || currentPosition >= files.size) return

        val file = files[currentPosition]
        AlertDialog.Builder(this)
            .setTitle("Delete File")
            .setMessage("Are you sure you want to delete ${file.name}?")
            .setPositiveButton("Delete") { _, _ ->
                if (file.delete()) {
                    val toggledFile = getToggledFile(file)
                    toggledFile?.delete()

                    val filesToRemove = mutableListOf(file)
                    toggledFile?.let { filesToRemove.add(it) }
                    files.removeAll(filesToRemove)

                    mediaAdapter.notifyDataSetChanged()

                    if (files.isEmpty()) {
                        finish()
                    } else {
                        viewPager.setCurrentItem(min(currentPosition, files.size - 1), false)
                    }
                    Toast.makeText(this, "File(s) deleted", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}