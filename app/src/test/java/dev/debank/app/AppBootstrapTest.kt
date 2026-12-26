package dev.debank.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.db.DebankDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AppBootstrapTest {
    @Test
    fun `cache warm-up opens the database and is idempotent`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DebankDatabase.NAME)
        val container = AppContainer(context)
        try {
            container.warmUpCache()
            container.warmUpCache()
            assertThat(container.database.syncDao().getSync("accounts")).isNull()
        } finally {
            container.close()
            context.deleteDatabase(DebankDatabase.NAME)
        }
    }
}
