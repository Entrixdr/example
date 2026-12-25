package app.aisle.data

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import androidx.test.core.app.ApplicationProvider
import app.aisle.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppContainerTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `the container wires up working storage and uses the given clock`() = runBlocking {
        val container = AppContainer(app) { 42 }
        container.shopping.addStore("Market")
        container.shopping.addItem("Milk")
        assertEquals(42L, container.shopping.activeTrip.first()!!.items.single().addedAtMillis)
        assertEquals(ProductResult.NotFound, container.products.lookup("not a barcode"))
        container.settings.setLimit(5_000)
        assertEquals(5_000L, container.settings.settings.first().limitCents)
        val store = container.shopping.stores.first().single().id
        container.storeMap.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        assertEquals("Custard", container.storeMap.traces(store).first().single().sightings.single().name)
        container.aisleNow.choose(container.aisles.addAisle(store, "Aisle 4"))
        container.aisleNow.sawOnShelf(listOf(SeenProduct("Jam", 200)))
        assertEquals("Aisle 4", container.storeMap.everSeen(store).first().lines.single { it.name == "Jam" }.aisle?.name)
        val biscuits = (container.products.lookup("5000168198491") as ProductResult.Found).facts
        assertEquals("Digestive Biscuits", biscuits.name)
        container.compare.add(biscuits, asOfMillis = 1)
        assertEquals(biscuits, container.compare.checked.first().single().facts)
        assertEquals("Digestive Biscuits", container.productsOnPhone.find("5000168198491")?.name)
    }

    @Test
    fun `storage is opened once however many places ask for it at the same moment`() = runBlocking {
        val container = AppContainer(app) { 42 }
        val asked = (1..16).map {
            async(Dispatchers.IO) { Triple(container.settings, container.shopping, container.products) }
        }.awaitAll()
        assertEquals(1, asked.map { (a, b, c) -> listOf(a, b, c).map(System::identityHashCode) }.toSet().size)
        container.settings.setLimit(7_000)
        assertEquals(7_000L, container.settings.settings.first().limitCents)
    }

    @Test
    fun `nothing is backed up and nothing is sent unencrypted`() {
        val flags = app.applicationInfo.flags
        assertEquals(0, flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertEquals(0, flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
    }

    @Test
    fun `nothing in the app can report usage to Google`() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SERVICES)
        assertEquals(emptyList<String>(), info.services.orEmpty().map { it.name }.filter { "TransportBackendDiscovery" in it })
    }

    @Test
    fun `cloud backup and phone-to-phone transfer leave everything out`() {
        val all = setOf(
            "root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref",
        )
        assertEquals(mapOf("cloud-backup" to all, "device-transfer" to all), excludedDomains())
    }

    private fun excludedDomains(): Map<String, Set<String>> {
        val found = mutableMapOf<String, MutableSet<String>>()
        var section = ""
        val xml: XmlResourceParser = app.resources.getXml(R.xml.data_extraction_rules)
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name) {
                "cloud-backup", "device-transfer" -> section = xml.name
                "exclude" -> if (xml.getAttributeValue(null, "path") == ".") {
                    found.getOrPut(section, ::mutableSetOf) += xml.getAttributeValue(null, "domain")
                }
            }
        }
        return found
    }
}
