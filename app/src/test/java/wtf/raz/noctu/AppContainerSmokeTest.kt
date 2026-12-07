package wtf.raz.noctu

import org.junit.Assert.assertEquals
import org.junit.Test

class AppContainerSmokeTest {
    @Test
    fun applicationIdMatchesPackage() {
        assertEquals("wtf.raz.noctu", BuildConfig.APPLICATION_ID)
    }
}
