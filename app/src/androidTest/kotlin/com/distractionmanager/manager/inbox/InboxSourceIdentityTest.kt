package com.distractionmanager.manager.inbox

import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.rules.AppSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class InboxSourceIdentityTest {
    @Test
    fun resolvesVisibleAppIdentityOnlyForItsOwnAndroidProfile() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val profile = checkNotNull(sourceProfileId(context, Process.myUserHandle()))
            val directory = InboxSourceDirectory(context, iconSize = 24)
            val ownSource = AppSource(context.packageName, profile)
            val identity = directory.resolve(ownSource)

            assertEquals("Distraction Manager", identity.label)
            assertNotNull(identity.icon)
            assertEquals(24, identity.icon?.width)
            assertEquals(24, identity.icon?.height)
            assertEquals(InboxSourceIdentity(), directory.resolve(ownSource.copy(profileId = profile + 1)))
            assertEquals(InboxSourceIdentity(), directory.resolve(ownSource.copy(packageName = "app.synthetic.notinstalled")))
        }
}
