package com.ram.orais

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.RecyclerView
import java.io.File

class MediaViewerAdapter(private val files: List<File>) : RecyclerView.Adapter<MediaViewerAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imageView: ImageView = view.findViewById(R.id.imageView)
        val playerView: PlayerView = view.findViewById(R.id.playerView)
        var player: ExoPlayer? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_viewer, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = files.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val file = files[position]

        // Release any existing player first
        holder.player?.release()
        holder.player = null

        if (file.extension == "mp4") {
            holder.imageView.visibility = View.GONE
            holder.playerView.visibility = View.VISIBLE

            try {
                // Check if file exists and has valid size
                if (!file.exists()) {
                    Log.e("MEDIA_VIEWER", "File does not exist: ${file.absolutePath}")
                    Toast.makeText(holder.itemView.context, "Video file not found", Toast.LENGTH_SHORT).show()
                    return
                }

                if (file.length() == 0L) {
                    Log.e("MEDIA_VIEWER", "File is empty: ${file.absolutePath}")
                    Toast.makeText(holder.itemView.context, "Video file is empty", Toast.LENGTH_SHORT).show()
                    return
                }

                Log.d("MEDIA_VIEWER", "Loading video: ${file.absolutePath}, size: ${file.length()} bytes")

                // Create ExoPlayer instance
                val player = ExoPlayer.Builder(holder.itemView.context).build()
                holder.playerView.player = player
                holder.player = player

                // Add error listener
                player.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.e("MEDIA_VIEWER", "Playback error: ${error.message}", error)
                        Toast.makeText(
                            holder.itemView.context,
                            "Playback error: ${error.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        when (playbackState) {
                            Player.STATE_IDLE -> Log.d("MEDIA_VIEWER", "Player state: IDLE")
                            Player.STATE_BUFFERING -> Log.d("MEDIA_VIEWER", "Player state: BUFFERING")
                            Player.STATE_READY -> Log.d("MEDIA_VIEWER", "Player state: READY, duration: ${player.duration}ms")
                            Player.STATE_ENDED -> Log.d("MEDIA_VIEWER", "Player state: ENDED")
                        }
                    }
                })

                // Create MediaItem from file URI
                val mediaItem = MediaItem.fromUri(Uri.fromFile(file))
                player.setMediaItem(mediaItem)
                player.prepare()
                player.playWhenReady = true

            } catch (e: Exception) {
                Log.e("MEDIA_VIEWER", "Error loading video: ${e.message}", e)
                Toast.makeText(holder.itemView.context, "Error loading video: ${e.message}", Toast.LENGTH_SHORT).show()
            }

        } else {
            // Handle image files
            holder.playerView.visibility = View.GONE
            holder.imageView.visibility = View.VISIBLE

            try {
                // Load image efficiently
                val options = BitmapFactory.Options()
                options.inJustDecodeBounds = true
                BitmapFactory.decodeFile(file.absolutePath, options)

                val imageHeight = options.outHeight
                val imageWidth = options.outWidth

                // Calculate sample size for large images
                var inSampleSize = 1
                val reqWidth = 1920
                val reqHeight = 1920

                if (imageHeight > reqHeight || imageWidth > reqWidth) {
                    val halfHeight = imageHeight / 2
                    val halfWidth = imageWidth / 2

                    while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                        inSampleSize *= 2
                    }
                }

                options.inSampleSize = inSampleSize
                options.inJustDecodeBounds = false

                val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
                holder.imageView.setImageBitmap(bitmap)

            } catch (e: Exception) {
                Log.e("MEDIA_VIEWER", "Error loading image: ${e.message}", e)
                holder.imageView.setImageURI(Uri.fromFile(file))
            }
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.player?.release()
        holder.player = null
    }
}