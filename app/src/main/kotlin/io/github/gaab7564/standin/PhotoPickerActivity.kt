package io.github.gaab7564.standin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia

/** Invisible: it only opens the photo picker of Android, also for the floating window. */
class PhotoPickerActivity : ComponentActivity() {
    private val picker =
        registerForActivityResult(PickVisualMedia()) { uri ->
            if (uri != null) (application as StandInApp).store.addPhoto(uri)
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
    }
}
