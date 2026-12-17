package com.omrgrader.app

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.omrgrader.app.data.Repo
import com.omrgrader.app.ui.AppRoot
import org.opencv.android.OpenCVLoader

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!OpenCVLoader.initLocal()) Log.e("OMR", "OpenCV failed to load")
        Repo.init(applicationContext)
        setContent { AppRoot() }
    }
}
