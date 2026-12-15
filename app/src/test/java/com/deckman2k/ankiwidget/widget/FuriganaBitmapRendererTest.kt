package com.deckman2k.ankiwidget.widget

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FuriganaBitmapRendererTest {

    @Test
    fun rendersRubyFuriganaToBoundedBitmap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parsed = HtmlCardFormatter.parse("<ruby>食<rt>た</rt></ruby>べ<ruby>物<rt>もの</rt></ruby>")

        val bitmap = FuriganaBitmapRenderer.render(
            context = context,
            content = parsed,
            style = FuriganaBitmapRenderer.RenderStyle(
                textColor = Color.BLACK,
                furiganaColor = Color.DKGRAY,
                clozeColor = Color.BLUE
            ),
            targetWidthDp = 240f
        )

        assertNotNull(bitmap)
        assertTrue(bitmap!!.width in 1..760)
        assertTrue(bitmap.height in 1..420)
    }
}
