package com.blyzard.track

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** The list of saved tracks, newest first. Tap one to see it on the map. */
class TracksActivity : AppCompatActivity() {

    private lateinit var list: ListView
    private lateinit var empty: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tracks)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        list.setOnItemClickListener { parent, _, position, _ ->
            val track = parent.getItemAtPosition(position) as Track
            startActivity(
                Intent(this, TrackViewActivity::class.java).putExtra(TrackViewActivity.EXTRA_TRACK_ID, track.id)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val tracks = TrackDb.get(this).savedTracks()
        empty.visibility = if (tracks.isEmpty()) View.VISIBLE else View.GONE
        list.adapter = object : ArrayAdapter<Track>(this, android.R.layout.simple_list_item_2, android.R.id.text1, tracks) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent)
                val t = tracks[position]
                row.findViewById<TextView>(android.R.id.text1).text = t.name
                row.findViewById<TextView>(android.R.id.text2).text =
                    Format.dateTime(t.startedAt) + " · " +
                    Format.summary(t.pointCount, t.distanceM, (t.endedAt ?: t.startedAt) - t.startedAt)
                return row
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
