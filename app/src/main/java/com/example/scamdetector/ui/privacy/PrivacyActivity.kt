package com.example.scamdetector.ui.privacy

import android.os.Bundle
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import com.example.scamdetector.R

/**
 * Privacy policy screen.
 * Static content explaining the app's privacy stance.
 */
class PrivacyActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_privacy)

        findViewById<ImageView>(R.id.btnBackPrivacy).setOnClickListener { finish() }
    }
}
