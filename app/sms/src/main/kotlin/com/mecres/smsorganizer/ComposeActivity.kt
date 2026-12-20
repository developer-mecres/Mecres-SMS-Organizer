package com.mecres.smsorganizer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * Handles SEND / SENDTO with sms:, smsto:, mms:, mmsto: from other apps (required for the default-SMS role).
 * TODO(M3): open the compose screen with the recipient and body from the intent.
 */
class ComposeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
