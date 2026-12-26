package com.olive.app.ui.users.user.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocationMapAssetsTest {
    private fun readMapAsset(fileName: String): String {
        val asset = listOf(
            File("src/main/assets/map/$fileName"),
            File("app/src/main/assets/map/$fileName"),
        ).firstOrNull(File::isFile)
            ?: error("Missing bundled map asset: $fileName")
        return asset.readText()
    }

    @Test
    fun mapMarkerClassesKeepAbsolutePositioningSoPinsStayPinnedOnZoom() {
        val html = readMapAsset("map.html")
        val liveRule = Regex("""\.olive-live-marker\{[^}]*\}""").find(html)?.value
            ?: error("Missing .olive-live-marker CSS rule")
        val serviceRule = Regex("""\.olive-service-marker\{[^}]*\}""").find(html)?.value
            ?: error("Missing .olive-service-marker CSS rule")

        assertTrue(liveRule.contains("position:absolute"))
        assertTrue(liveRule.contains("top:0"))
        assertTrue(liveRule.contains("left:0"))
        assertFalse(liveRule.contains("position:relative"))

        assertTrue(serviceRule.contains("position:absolute"))
        assertTrue(serviceRule.contains("top:0"))
        assertTrue(serviceRule.contains("left:0"))
        assertFalse(serviceRule.contains("position:relative"))
    }

    @Test
    fun mapResizesDotsOnZoomEndInsteadOfEveryZoomFrame() {
        val js = readMapAsset("map.js")
        assertTrue(js.contains("mbMap.on('zoomend'"))
        assertFalse(js.contains("mbMap.on('zoom'"))
    }

    @Test
    fun mapUsesConfiguredLightAndDarkStylesAndSupportsLiveThemeSwitch() {
        val html = readMapAsset("map.html")
        val js = readMapAsset("map.js")
        assertTrue(html.contains("""html[data-theme="dark"]"""))
        assertTrue(js.contains("mapbox://styles/tanmaymalik/cmwn3afx4002m01sr80u4bzdl"))
        assertTrue(js.contains("mapbox://styles/tanmaymalik/cmx5fcbnq000f01ss1qnz3jbn"))
        assertTrue(js.contains("window.oliveSetTheme"))
        assertTrue(js.contains("mbMap.setStyle(currentStyleUrl())"))
    }

    @Test
    fun mapUsesTransparentLoadSurfaceBrightDarkRouteAndNavigationRecenter() {
        val html = readMapAsset("map.html")
        val js = readMapAsset("map.js")
        assertTrue(html.contains("html,body{height:100%;width:100%;margin:0;overflow:hidden;background:transparent}"))
        assertTrue(html.contains("""html[data-theme="light"],html[data-theme="light"] body,html[data-theme="light"] #map{background:#f1ede4}"""))
        assertTrue(js.contains("'#7DD3FC'"))
        assertTrue(js.contains("'line-emissive-strength'"))
        assertTrue(js.contains("window.oliveRecenter = function (resumeNavigation, resumeHeading)"))
        assertTrue(js.contains("window.oliveRecenter(true)"))
    }

    @Test
    fun mapAppearsOnceItsStyleIsReadyAndOpensAtTheGivenPlace() {
        val js = readMapAsset("map.js")
        val styleHandler = js.substringAfter("mbMap.on('style.load'").substringBefore("mbMap.once('idle'")
        assertTrue(styleHandler.lastIndexOf("revealMap()") > styleHandler.lastIndexOf("pendingFollowCall"))
        assertTrue(js.contains("mbMap.once('idle', revealMap)"))
        assertTrue(js.contains("center: hasStart ? [startLng, startLat] : [-113.4938, 53.5461]"))
    }

    @Test
    fun mapKeepsTheCommandsThatOtherScreensUse() {
        val js = readMapAsset("map.js")
        listOf(
            "oliveSetFollow", "oliveRecenter", "oliveSetHeading", "oliveZoomIn", "oliveZoomOut",
            "oliveResizeTo", "oliveSetTheme", "oliveSetChrome", "oliveShowPlace", "oliveSetNorthUp",
        ).forEach { assertTrue(it, js.contains("window.$it = function")) }
    }

    @Test
    fun guidanceTurnsWithTheRouteAndLocksHandGestures() {
        val js = readMapAsset("map.js")
        assertTrue(js.contains("setRouteLock(headingUp && navigatingActive)"))
        val lock = js.substringAfter("function setRouteLock(locked)").substringBefore("function reportError")
        listOf("dragPan", "dragRotate", "touchPitch", "disableRotation()").forEach { assertTrue(it, lock.contains(it)) }
        val bearing = js.substringAfter("function cameraBearing(fallback)").substringBefore("function ownPosition")
        assertTrue(bearing.contains("if (navigatingActive)") && bearing.contains("routeAheadBearing("))
        assertTrue(js.substringAfter("window.oliveResetNorth = function").substringBefore("window.oliveZoomIn").contains("setRouteLock(false)"))
    }

    @Test
    fun northUpCompassHoldsDuringGuidanceAndCreditsStayBottomLeft() {
        val js = readMapAsset("map.js")
        val northUp = js.substringAfter("window.oliveSetNorthUp = function").substringBefore("window.oliveResetNorth = function")
        assertTrue(northUp.contains("window.oliveResetNorth()") && northUp.contains("applyNorthLock()"))
        val recenter = js.substringAfter("window.oliveRecenter = function").substringBefore("function startMap")
        assertTrue(recenter.contains("headingUp = !northUp;") && recenter.contains("northUp ? 0 : cameraBearing("))
        assertTrue(js.contains("attributionControl: false"))
        assertTrue(js.contains("mbMap.addControl(new mapboxgl.AttributionControl(), 'bottom-left')"))
        assertFalse(js.contains("logoPosition"))
        assertFalse(readMapAsset("map.html").contains(".mapboxgl-ctrl-logo{display:none"))
    }
}
