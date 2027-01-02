package com.remmium

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Only this entry point accepts external intents. */
class EntryActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        startActivity(Intent(this, MainActivity::class.java).setAction(intent.action).setData(intent.data)
            .putExtra(android.app.SearchManager.QUERY, intent.getStringExtra(android.app.SearchManager.QUERY))
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        finish()
    }
}
