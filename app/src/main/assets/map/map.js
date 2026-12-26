// Safe-app users and safe contacts: Google-Maps-style native 60fps Mapbox GL v3 map engine.
const mapEl = document.getElementById('map');
const hashParams = new URLSearchParams(location.hash.slice(1));
const token = hashParams.get('mapbox');
const LIGHT_STYLE = 'mapbox://styles/tanmaymalik/cmwn3afx4002m01sr80u4bzdl';
const DARK_STYLE = 'mapbox://styles/tanmaymalik/cmx5fcbnq000f01ss1qnz3jbn';
let darkTheme = hashParams.get('theme') === 'dark';
document.documentElement.dataset.theme = darkTheme ? 'dark' : 'light';
function currentStyleUrl() { return darkTheme ? DARK_STYLE : LIGHT_STYLE; }
const EARTH_RADIUS_M = 6371000;
// The app passes the first position in the local page address, so the map opens there straight away.
const startLat = parseFloat(hashParams.get('lat'));
const startLng = parseFloat(hashParams.get('lng'));
const hasStart = Number.isFinite(startLat) && Number.isFinite(startLng) &&
  Math.abs(startLat) <= 90 && Math.abs(startLng) <= 180;

let mbMap = null;
let mapReady = false;
let styleLoaded = false;
let lastResizeHeight = 0;

let points = [];
const markers = Object.create(null);
const markerAnimations = Object.create(null);
const markerTargets = Object.create(null);
const markerCoords = Object.create(null);
const trails = Object.create(null);
const supportMarkers = Object.create(null);

let followEnabled = false;
let followUid = null;
let followFocusPending = false;
let followCloseMode = false;
let headingUp = false;
let navigatingActive = false;
let routeLocked = false;
let userHeadingDeg = null;
// The main map's compass is on: north stays at the top, also during guidance.
let northUp = false;
let lastReportedBearing = 0;
let cameraLoopFrame = 0;

let selectionMarker = null;
let selectionEnabled = false;
let detailsOnlyForSelectedPoint = false;
let selectedPointUid = null;

let pendingPointsCall = null;
let pendingServicesCall = null;
let pendingRouteCall = null;
let pendingSelectionCall = null;
let pendingFollowCall = null;
let pendingHeadingCall = null;
let activeRouteCoords = [];
let chromeTop = 0;
let chromeBottom = 0;
let paddingFromHost = false;
let pendingMove = null;
let cameraEaseUntil = 0;

// Follows the phone's reduced motion setting: the camera and markers then jump instead of gliding.
const motionQuery = window.matchMedia ? window.matchMedia('(prefers-reduced-motion:reduce)') : null;
function cameraStep(share) { return motionQuery && motionQuery.matches ? 1 : share; }

function computeBearingDegrees(fromLat, fromLng, toLat, toLng) {
  const rad = Math.PI / 180;
  const lat1 = fromLat * rad;
  const lat2 = toLat * rad;
  const dLng = (toLng - fromLng) * rad;
  const y = Math.sin(dLng) * Math.cos(lat2);
  const x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLng);
  return normalizeDeg(Math.atan2(y, x) * (180 / Math.PI));
}

// How far ahead along the route the camera looks, so a turn swings to the top as it is reached.
const ROUTE_LOOKAHEAD_M = 25;

// Direction of the route just ahead of a position, or null without a route. Guidance keeps this at the top.
function routeAheadBearing(lat, lng) {
  const line = activeRouteCoords;
  if (!line || line.length < 2) return null;
  const scale = Math.cos(lat * Math.PI / 180);
  let best = null;
  for (let i = 0; i < line.length - 1; i++) {
    const ax = (line[i][1] - lng) * scale;
    const ay = line[i][0] - lat;
    const dx = (line[i + 1][1] - line[i][1]) * scale;
    const dy = line[i + 1][0] - line[i][0];
    const length = dx * dx + dy * dy;
    const t = length > 0 ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / length)) : 0;
    const distance = (ax + t * dx) ** 2 + (ay + t * dy) ** 2;
    // Ties go to the later segment, so standing on a corner already faces the new street.
    if (!best || distance <= best.distance + 1e-12) best = { index: i, t: t, distance: distance };
  }
  const a = line[best.index];
  const b = line[best.index + 1];
  const from = [a[0] + (b[0] - a[0]) * best.t, a[1] + (b[1] - a[1]) * best.t];
  let at = from;
  let left = ROUTE_LOOKAHEAD_M;
  for (let i = best.index + 1; i < line.length; i++) {
    const step = haversineMeters(at[0], at[1], line[i][0], line[i][1]);
    if (step >= left) {
      const share = left / step;
      at = [at[0] + (line[i][0] - at[0]) * share, at[1] + (line[i][1] - at[1]) * share];
      break;
    }
    left -= step;
    at = line[i];
  }
  if (haversineMeters(from[0], from[1], at[0], at[1]) < 1) {
    return computeBearingDegrees(a[0], a[1], b[0], b[1]);
  }
  return computeBearingDegrees(from[0], from[1], at[0], at[1]);
}

// During guidance the map is locked to the route: it cannot be dragged, turned or tilted by hand.
// Pinch zoom stays, centred, so the route stays in place.
function setRouteLock(locked) {
  if (!mbMap || routeLocked === locked) return;
  routeLocked = locked;
  const change = locked ? 'disable' : 'enable';
  mbMap.dragPan?.[change]();
  mbMap.dragRotate?.[change]();
  mbMap.touchPitch?.[change]();
  mbMap.keyboard?.[change]();
  const pinch = mbMap.touchZoomRotate;
  if (!pinch) {
    applyNorthLock();
    return;
  }
  pinch.disable();
  if (locked) {
    pinch.enable({ around: 'center' });
    pinch.disableRotation();
  } else {
    pinch.enable();
    pinch.enableRotation();
  }
  applyNorthLock();
}

// With north up the map can still be dragged and zoomed, but not turned by hand.
function applyNorthLock() {
  if (!mbMap || routeLocked) return;
  mbMap.dragRotate?.[northUp ? 'disable' : 'enable']();
  mbMap.touchZoomRotate?.[northUp ? 'disableRotation' : 'enableRotation']();
}

function reportError() {
  document.title = 'olive-map-error';
}

function haversineMeters(lat1, lng1, lat2, lng2) {
  const rad = Math.PI / 180;
  const dLat = (lat2 - lat1) * rad;
  const dLng = (lng2 - lng1) * rad;
  const a = Math.sin(dLat / 2) ** 2 +
    Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLng / 2) ** 2;
  return EARTH_RADIUS_M * 2 * Math.asin(Math.min(1, Math.sqrt(a)));
}

function toLatLngObj(v) {
  if (!v) return { lat: 0, lng: 0 };
  if (Array.isArray(v)) return { lat: v[0], lng: v[1] };
  return { lat: v.lat, lng: v.lng };
}

function normalizeDeg(deg) {
  if (!Number.isFinite(deg)) return 0;
  return ((deg % 360) + 360) % 360;
}

function shortestDelta(fromDeg, toDeg) {
  let d = (normalizeDeg(toDeg) - normalizeDeg(fromDeg)) % 360;
  if (d > 180) d -= 360;
  if (d <= -180) d += 360;
  return d;
}

// Preserved map helper surface used by Android instrumentation tests.
const map = {
  getCenter() {
    if (!mbMap) return { lat: 53.5461, lng: -113.4938 };
    const c = mbMap.getCenter();
    return { lat: c.lat, lng: c.lng };
  },
  distance(a, b) {
    const p1 = toLatLngObj(a);
    const p2 = toLatLngObj(b);
    return haversineMeters(p1.lat, p1.lng, p2.lat, p2.lng);
  }
};

// Keeps the camera centre inside the part of the map that the search bar and bottom sheet leave free.
// While driving, the position sits lower so more of the road ahead is visible.
// Returns whether the padding changed, which also stops a camera move that is under way.
function applyCameraPadding() {
  if (!mbMap || !paddingFromHost) return false;
  const height = mapEl.clientHeight || 0;
  const bottom = Math.min(chromeBottom, Math.round(height * 0.6));
  const room = Math.max(0, height - bottom);
  let top = Math.min(chromeTop, Math.max(0, room - 120));
  if (navigatingActive && headingUp) top = Math.max(top, Math.round(room * 0.5));
  const current = mbMap.getPadding();
  if (Math.abs((current.top || 0) - top) < 1 && Math.abs((current.bottom || 0) - bottom) < 1) return false;
  mbMap.setPadding({ top: top, bottom: bottom, left: 0, right: 0 });
  return true;
}

// Starts a camera move and remembers it, so it can carry on if the sheet changes height meanwhile.
function moveCameraTo(move, duration) {
  pendingMove = { run: move, until: performance.now() + duration };
  cameraEaseUntil = performance.now() + duration + 40;
  move();
}

// Credits (logo and attribution) go to the very bottom left, or just above whatever covers that corner.
window.oliveSetChrome = function (top, bottom, creditsBottom, creditsLeft) {
  chromeTop = Math.max(0, Number(top) || 0);
  chromeBottom = Math.max(0, Number(bottom) || 0);
  paddingFromHost = true;
  const creditsAt = Number.isFinite(creditsBottom) ? Math.max(0, creditsBottom) : chromeBottom;
  mapEl.querySelectorAll('.mapboxgl-ctrl-bottom-left').forEach(corner => {
    corner.style.bottom = creditsAt + 'px';
    corner.style.left = Math.max(0, Number(creditsLeft) || 0) + 'px';
  });
  // A map the user has moved by hand during guidance must not shift under their finger.
  if ((!navigatingActive || headingUp || (northUp && followEnabled)) && applyCameraPadding() &&
    pendingMove && performance.now() < pendingMove.until) pendingMove.run();
};

window.oliveShowPlace = function (latitude, longitude) {
  if (!mbMap || !Number.isFinite(latitude) || !Number.isFinite(longitude)) return;
  applyCameraPadding();
  const zoom = Math.max(mbMap.getZoom(), 15);
  moveCameraTo(() => mbMap.easeTo({ center: [longitude, latitude], zoom: zoom, duration: 450 }), 450);
};

function closeFollowZoom() {
  if (!mbMap) return 16;
  return Math.max(mbMap.getMinZoom(), mbMap.getMaxZoom() - 3);
}

function updateOwnHeadingCones() {
  const currentBearing = mbMap ? mbMap.getBearing() : 0;
  points.forEach(point => {
    if (!point.own) return;
    const uid = point.uid || point.name;
    const marker = markers[uid];
    if (!marker) return;
    const el = marker.getElement();
    const cone = el?.querySelector('.olive-heading-cone');
    if (!cone) return;
    if (userHeadingDeg === null || !Number.isFinite(userHeadingDeg)) {
      cone.style.display = 'none';
    } else {
      cone.style.display = 'block';
      const rel = userHeadingDeg - currentBearing;
      cone.style.transform = 'rotate(' + rel.toFixed(1) + 'deg)';
    }
  });
}

// The route ahead during guidance, otherwise the way the phone faces.
function cameraBearing(fallback) {
  if (navigatingActive) {
    const at = (followUid && markerCoords[followUid]) || ownPosition();
    const ahead = at ? routeAheadBearing(at.lat, at.lng) : null;
    if (ahead !== null) return ahead;
  }
  return userHeadingDeg !== null && Number.isFinite(userHeadingDeg) ? userHeadingDeg : fallback;
}

function ownPosition() {
  const own = points.find(point => point.own);
  if (own) return { lat: own.latitude, lng: own.longitude };
  return activeRouteCoords.length ? { lat: activeRouteCoords[0][0], lng: activeRouteCoords[0][1] } : null;
}

function updateHeadingCameraLoop() {
  cameraLoopFrame = 0;
  if (!mbMap || !headingUp) return;
  if ((mbMap.isZooming && mbMap.isZooming()) || performance.now() < cameraEaseUntil) {
    cameraLoopFrame = requestAnimationFrame(updateHeadingCameraLoop);
    return;
  }
  const curBearing = mbMap.getBearing();
  const targetBearing = cameraBearing(curBearing);
  const bDelta = shortestDelta(curBearing, targetBearing);
  const bearingMoving = Math.abs(bDelta) >= 0.15;
  const nextBearing = bearingMoving ? curBearing + bDelta * cameraStep(0.2) : targetBearing;

  const curPitch = mbMap.getPitch();
  const targetPitch = navigatingActive ? 50 : 0;
  const pitchMoving = Math.abs(targetPitch - curPitch) >= 0.25;
  const nextPitch = pitchMoving ? curPitch + (targetPitch - curPitch) * cameraStep(0.16) : targetPitch;

  let centerMoved = false;
  let nextCenter = null;
  if (followEnabled) {
    const trackedPos = (followUid && markerCoords[followUid])
      ? markerCoords[followUid]
      : (navigatingActive && activeRouteCoords.length
          ? { lat: activeRouteCoords[0][0], lng: activeRouteCoords[0][1] }
          : null);
    if (trackedPos) {
      const c = mbMap.getCenter();
      if (haversineMeters(c.lat, c.lng, trackedPos.lat, trackedPos.lng) >= 0.4) {
        nextCenter = [trackedPos.lng, trackedPos.lat];
        centerMoved = true;
      }
    }
  }

  let nextZoom = null;
  if (followEnabled && followFocusPending) {
    const z = mbMap.getZoom();
    const targetZ = navigatingActive ? 16.5 : Math.max(z, followCloseMode ? closeFollowZoom() : 15.5);
    if (Math.abs(targetZ - z) < 0.05) {
      followFocusPending = false;
    } else {
      nextZoom = z + (targetZ - z) * cameraStep(0.18);
    }
  }

  if (bearingMoving || pitchMoving || centerMoved || nextZoom !== null) {
    const jumpOpts = { bearing: nextBearing, pitch: nextPitch };
    if (nextCenter) jumpOpts.center = nextCenter;
    if (nextZoom !== null) jumpOpts.zoom = nextZoom;
    mbMap.jumpTo(jumpOpts);
    updateOwnHeadingCones();
  }

  const markerAnimating = !!(followEnabled && followUid && markerAnimations[followUid]);
  if (headingUp && (bearingMoving || pitchMoving || followFocusPending || markerAnimating)) {
    cameraLoopFrame = requestAnimationFrame(updateHeadingCameraLoop);
  }
}

function startHeadingCameraLoop() {
  if (!cameraLoopFrame && headingUp && mbMap) {
    cameraLoopFrame = requestAnimationFrame(updateHeadingCameraLoop);
  }
}

function stopHeadingCameraLoop() {
  if (cameraLoopFrame) {
    cancelAnimationFrame(cameraLoopFrame);
    cameraLoopFrame = 0;
  }
}

function markerDotClass(point) {
  return point.blue
    ? 'olive-own-live-dot'
    : (point.live ? 'olive-live-dot' : (point.lastKnown ? 'olive-last-known-dot' : 'olive-contact-dot'));
}

function markerStyleKey(point) {
  return (point.own ? 'own:' : '') +
    (point.blue ? 'blue' : (point.live ? 'live' : (point.lastKnown ? 'last-known' : 'contact')));
}

function markerSizePx(point) {
  const closeSize = (point.live || point.lastKnown) ? 28 : 24;
  const zoom = mbMap ? mbMap.getZoom() : 12;
  const zoomProgress = Math.max(0, Math.min(1, (zoom - 3) / 10));
  return Math.round(18 + (closeSize - 18) * zoomProgress);
}

function styleDotElement(dot, point) {
  const size = markerSizePx(point);
  const border = size >= 20 ? 3 : 2;
  dot.className = markerDotClass(point);
  dot.style.width = size + 'px';
  dot.style.height = size + 'px';
  dot.style.border = border + 'px solid #ffffff';
}

function createMarkerElement(point) {
  const wrap = document.createElement('div');
  wrap.className = 'olive-live-marker';
  const dot = document.createElement('div');
  styleDotElement(dot, point);
  wrap.appendChild(dot); // Keep dot as firstChild for LocationMapMotionUiTest
  if (point.own) {
    const cone = document.createElement('div');
    cone.className = 'olive-heading-cone';
    cone.innerHTML =
      '<svg viewBox="0 0 80 80" aria-hidden="true">' +
      '<defs><radialGradient id="oliveConeGrad" cx="50%" cy="50%" r="50%">' +
      '<stop offset="0%" stop-color="rgba(26,115,232,0.48)"/>' +
      '<stop offset="75%" stop-color="rgba(26,115,232,0.16)"/>' +
      '<stop offset="100%" stop-color="rgba(26,115,232,0)"/></radialGradient></defs>' +
      '<path d="M40 40 L16 6 A38 38 0 0 1 64 6 Z" fill="url(#oliveConeGrad)"/></svg>';
    wrap.appendChild(cone);
  }
  return wrap;
}

function buildAccuracyGeoJson(tracked) {
  if (!tracked || !tracked.accuracy || tracked.accuracy <= 0) {
    return { type: 'FeatureCollection', features: [] };
  }
  const steps = 64;
  const lat = tracked.latitude;
  const lng = tracked.longitude;
  const radiusM = tracked.accuracy;
  const dLat = (radiusM / EARTH_RADIUS_M) * (180 / Math.PI);
  const dLng = dLat / Math.max(0.05, Math.cos(lat * Math.PI / 180));
  const coords = [];
  for (let i = 0; i <= steps; i++) {
    const theta = (i / steps) * 2 * Math.PI;
    coords.push([lng + dLng * Math.cos(theta), lat + dLat * Math.sin(theta)]);
  }
  const color = tracked.blue ? '#1a73e8' : (darkTheme ? '#e53935' : '#c52b25');
  return {
    type: 'FeatureCollection',
    features: [{
      type: 'Feature',
      properties: { color: color },
      geometry: { type: 'Polygon', coordinates: [coords] }
    }]
  };
}

function animateMarkerTo(uid, marker, targetLat, targetLng, duration) {
  if (markerAnimations[uid]) cancelAnimationFrame(markerAnimations[uid]);
  const start = marker.getLngLat();
  const began = performance.now();
  if (cameraStep(0) === 1) duration = 1;
  function frame(now) {
    const progress = Math.min(1, (now - began) / duration);
    const eased = 1 - Math.pow(1 - progress, 3);
    const lat = start.lat + (targetLat - start.lat) * eased;
    const lng = start.lng + (targetLng - start.lng) * eased;
    marker.setLngLat([lng, lat]);
    markerCoords[uid] = { lat: lat, lng: lng };
    if (followEnabled && followUid === uid && mbMap) {
      if (headingUp) startHeadingCameraLoop();
      else mbMap.jumpTo({ center: [lng, lat] });
    }
    if (progress < 1) {
      markerAnimations[uid] = requestAnimationFrame(frame);
    } else {
      delete markerAnimations[uid];
    }
  }
  markerAnimations[uid] = requestAnimationFrame(frame);
}

function fitLngLatPoints(lngLatList, maxZoom, padding) {
  if (!mbMap || !lngLatList.length) return;
  if (lngLatList.length === 1) {
    moveCameraTo(() => mbMap.easeTo({ center: lngLatList[0], zoom: maxZoom || 14, duration: 450 }), 450);
    return;
  }
  const bounds = new mapboxgl.LngLatBounds(lngLatList[0], lngLatList[0]);
  for (let i = 1; i < lngLatList.length; i++) bounds.extend(lngLatList[i]);
  const edge = padding || 44;
  moveCameraTo(() => {
    if (!paddingFromHost) {
      mbMap.fitBounds(bounds, { padding: edge, maxZoom: maxZoom || 14, duration: 500 });
      return;
    }
    const height = mapEl.clientHeight || 0;
    const edges = {
      top: edge + Math.min(chromeTop, Math.round(height * 0.2)),
      bottom: edge + Math.min(chromeBottom, Math.round(height * 0.5)),
      left: edge,
      right: edge
    };
    // The padding set by the host stays in charge once the fit is done.
    mbMap.fitBounds(bounds, { padding: edges, maxZoom: maxZoom || 14, duration: 500, retainPadding: false });
  }, 500);
}

function createServiceDotElement(saved) {
  const wrap = document.createElement('div');
  wrap.className = 'olive-service-marker';
  const dot = document.createElement('div');
  dot.className = saved ? 'olive-service-dot olive-service-saved' : 'olive-service-dot';
  wrap.appendChild(dot);
  return wrap;
}

window.oliveResizeTo = function (height) {
  if (!height || height === lastResizeHeight) return;
  lastResizeHeight = height;
  mapEl.style.height = height + 'px';
  if (mbMap) mbMap.resize();
};

window.oliveSetTheme = function (isDark) {
  const nextDark = Boolean(isDark);
  document.documentElement.dataset.theme = nextDark ? 'dark' : 'light';
  if (nextDark === darkTheme) return;
  darkTheme = nextDark;
  if (!mbMap) return;
  if (pendingPointsCall) pendingPointsCall = [pendingPointsCall[0], false, pendingPointsCall[2]];
  if (pendingServicesCall) pendingServicesCall = [pendingServicesCall[0], false];
  if (pendingRouteCall) pendingRouteCall = [pendingRouteCall[0], false];
  styleLoaded = false;
  mbMap.setStyle(currentStyleUrl());
};

window.oliveReportMapCenter = function () {
  if (!window.OliveMapViewport || !mbMap) return;
  const c = mbMap.getCenter();
  OliveMapViewport.selected(c.lat, c.lng);
};

// paused: the map was moved by hand, so it stops turning where it is instead of swinging back to north.
window.oliveSetHeading = function (degrees, enabled, navigating, paused) {
  pendingHeadingCall = [degrees, enabled, navigating, paused];
  const nextHeadingUp = !!enabled;
  const guidanceChanged = navigatingActive !== !!navigating;
  navigatingActive = !!navigating;
  userHeadingDeg = Number.isFinite(degrees) ? normalizeDeg(degrees) : null;
  updateOwnHeadingCones();
  if (!mbMap || !styleLoaded) return;
  const modeChanged = !paused && headingUp !== nextHeadingUp;
  headingUp = nextHeadingUp;
  setRouteLock(headingUp && navigatingActive);
  if (modeChanged || guidanceChanged) applyCameraPadding();
  if (nextHeadingUp) {
    if (navigatingActive && (modeChanged || guidanceChanged)) {
      followEnabled = true;
      followFocusPending = true;
    }
    if (modeChanged || !cameraLoopFrame) startHeadingCameraLoop();
  } else {
    stopHeadingCameraLoop();
    // Guidance can end after the map was moved by hand, which has already switched heading-up off.
    if (modeChanged || (guidanceChanged && !navigatingActive)) {
      cameraEaseUntil = performance.now() + 390;
      mbMap.easeTo({ bearing: 0, pitch: 0, duration: 350 });
      lastReportedBearing = 0;
      window.OliveMapCamera?.onBearingChanged(0);
    }
  }
};

// The compass of the main map. On turns north to the top and keeps it there.
window.oliveSetNorthUp = function (on) {
  const changed = northUp !== !!on;
  northUp = !!on;
  if (!northUp) {
    applyNorthLock();
    return;
  }
  if (changed || headingUp) window.oliveResetNorth();
  applyNorthLock();
};

window.oliveResetNorth = function () {
  headingUp = false;
  setRouteLock(false);
  pendingHeadingCall = [userHeadingDeg, false, navigatingActive];
  stopHeadingCameraLoop();
  if (mbMap) {
    cameraEaseUntil = performance.now() + 390;
    mbMap.easeTo({ bearing: 0, pitch: 0, duration: 350 });
    lastReportedBearing = 0;
    window.OliveMapCamera?.onBearingChanged(0);
  }
};

window.oliveZoomIn = function () {
  if (mbMap) mbMap.zoomIn({ duration: 220 });
};

window.oliveZoomOut = function () {
  if (mbMap) mbMap.zoomOut({ duration: 220 });
};

window.oliveRecenter = function (resumeNavigation, resumeHeading) {
  if (!mbMap) return;
  const ownPoint = points.find(point => point.own) ||
    (followUid && points.find(point => (point.uid || point.name) === followUid)) ||
    points[0] ||
    (activeRouteCoords.length
      ? { latitude: activeRouteCoords[0][0], longitude: activeRouteCoords[0][1] }
      : null);
  if (resumeNavigation || navigatingActive) {
    if (!ownPoint) return;
    followEnabled = true;
    headingUp = !northUp;
    pendingHeadingCall = [userHeadingDeg, headingUp, true];
    followFocusPending = !northUp;
    navigatingActive = true;
    setRouteLock(headingUp);
    applyCameraPadding();
    const targetBearing = northUp ? 0 : cameraBearing(mbMap.getBearing());
    cameraEaseUntil = performance.now() + 490;
    mbMap.easeTo({
      center: [ownPoint.longitude, ownPoint.latitude],
      zoom: Math.max(mbMap.getZoom(), 16.5),
      pitch: northUp ? 0 : 50,
      bearing: targetBearing,
      duration: 450
    });
    startHeadingCameraLoop();
  } else {
    const wantHeading = !!resumeHeading || headingUp;
    if (ownPoint) followEnabled = true;
    if (wantHeading) {
      headingUp = true;
      pendingHeadingCall = [userHeadingDeg, true, false];
    }
    const opts = { duration: 450 };
    if (ownPoint) {
      opts.center = [ownPoint.longitude, ownPoint.latitude];
      opts.zoom = Math.max(mbMap.getZoom(), 15);
    }
    if (wantHeading && userHeadingDeg !== null && Number.isFinite(userHeadingDeg)) {
      opts.bearing = userHeadingDeg;
      opts.pitch = 0;
    }
    if (opts.center || opts.bearing !== undefined) {
      cameraEaseUntil = performance.now() + 490;
      mbMap.easeTo(opts);
    }
    if (wantHeading) startHeadingCameraLoop();
  }
};

window.oliveSetFollow = function (enabled, uid, focusClose, fromPointsSync) {
  pendingFollowCall = { enabled: !!enabled, uid: uid || null, focusClose: !!focusClose };
  if (!mbMap || !styleLoaded) return;
  if (!enabled || followUid !== (uid || null)) {
    followFocusPending = false;
    if (!enabled) followCloseMode = false;
  }
  followEnabled = !!enabled;
  followUid = uid || null;
  if (followEnabled && focusClose) {
    followFocusPending = true;
    followCloseMode = true;
  }
  if (followEnabled) {
    const target = points.find(point => (point.uid || point.name) === followUid);
    if (target) {
      if (detailsOnlyForSelectedPoint && selectedPointUid !== followUid && !fromPointsSync) {
        selectedPointUid = followUid;
        window.oliveSetPoints(points, false, true, true);
      }
      if (headingUp) {
        startHeadingCameraLoop();
      } else if (followFocusPending) {
        followFocusPending = false;
        mbMap.easeTo({
          center: [target.longitude, target.latitude],
          zoom: closeFollowZoom(),
          duration: 450
        });
      } else if (followCloseMode) {
        mbMap.easeTo({
          center: [target.longitude, target.latitude],
          zoom: Math.max(mbMap.getZoom(), closeFollowZoom()),
          duration: 380
        });
      } else {
        mbMap.easeTo({
          center: [target.longitude, target.latitude],
          duration: 380
        });
      }
    }
  }
};

window.oliveSetPoints = function (next, moveCamera, hideUnselectedDetails, skipFollowSync) {
  pendingPointsCall = [next, !!moveCamera, !!hideUnselectedDetails];
  if (!mbMap || !styleLoaded) return;
  const firstLocation = points.length === 0 && next && next.length > 0;
  points = next || [];
  detailsOnlyForSelectedPoint = !!hideUnselectedDetails;
  if (selectedPointUid && !points.some(point => (point.uid || point.name) === selectedPointUid)) {
    selectedPointUid = null;
  }

  const active = Object.create(null);
  const trailFeatures = [];

  points.forEach(point => {
    const uid = point.uid || point.name;
    active[uid] = true;
    const label = point.label || point.name;
    const pointIsSelected = !detailsOnlyForSelectedPoint || selectedPointUid === uid;
    let marker = markers[uid];

    if (!marker) {
      const el = createMarkerElement(point);
      const popup = new mapboxgl.Popup({ offset: 18, closeButton: false }).setText(label);
      const mbMarker = new mapboxgl.Marker({ element: el, anchor: 'center' })
        .setLngLat([point.longitude, point.latitude])
        .setPopup(pointIsSelected ? popup : null)
        .addTo(mbMap);

      marker = {
        _mb: mbMarker,
        _popup: popup,
        _el: el,
        _oliveStyle: markerStyleKey(point),
        _olivePoint: point,
        getLatLng() {
          const ll = markerCoords[uid] || mbMarker.getLngLat();
          return { lat: ll.lat, lng: ll.lng };
        },
        getElement() {
          return el;
        },
        setLngLat(pair) {
          mbMarker.setLngLat([pair[1], pair[0]]);
        },
        openPopup() {
          if (!mbMarker.getPopup()) mbMarker.setPopup(popup);
          if (!popup.isOpen()) mbMarker.togglePopup();
        }
      };

      el.addEventListener('click', function (ev) {
        ev.stopPropagation();
        if (detailsOnlyForSelectedPoint) {
          selectedPointUid = uid;
          window.oliveSetPoints(points, false, true);
          marker.openPopup();
        } else if (pointIsSelected) {
          if (!popup.isOpen()) mbMarker.togglePopup();
        }
      });

      markers[uid] = marker;
      markerCoords[uid] = { lat: point.latitude, lng: point.longitude };
    } else {
      const styleKey = markerStyleKey(point);
      if (marker._oliveStyle !== styleKey) {
        styleDotElement(marker._el.firstChild, point);
        marker._oliveStyle = styleKey;
      }
      marker._olivePoint = point;
      marker._popup.setText(label);
      if (pointIsSelected) {
        if (!marker._mb.getPopup()) marker._mb.setPopup(marker._popup);
      } else {
        if (marker._popup.isOpen()) marker._popup.remove();
        marker._mb.setPopup(null);
      }
      const oldTarget = markerTargets[uid];
      if (!oldTarget || oldTarget[0] !== point.latitude || oldTarget[1] !== point.longitude) {
        animateMarkerTo(uid, marker._mb, point.latitude, point.longitude, 1200);
      }
    }
    markerTargets[uid] = [point.latitude, point.longitude];

    const trailPoints = (point.trail || []).map(entry => [entry.latitude, entry.longitude]);
    if (pointIsSelected && trailPoints.length > 1) {
      trails[uid] = {
        getLatLngs() { return trailPoints; }
      };
      trailFeatures.push({
        type: 'Feature',
        properties: { color: point.blue ? '#1a73e8' : (darkTheme ? '#e53935' : '#c52b25') },
        geometry: {
          type: 'LineString',
          coordinates: trailPoints.map(pair => [pair[1], pair[0]])
        }
      });
    } else {
      delete trails[uid];
    }
  });

  Object.keys(markers).forEach(uid => {
    if (!active[uid]) {
      if (markerAnimations[uid]) cancelAnimationFrame(markerAnimations[uid]);
      delete markerAnimations[uid];
      delete markerTargets[uid];
      delete markerCoords[uid];
      markers[uid]._mb.remove();
      delete markers[uid];
      delete trails[uid];
    }
  });

  mbMap.getSource('olive-trails-source')?.setData({
    type: 'FeatureCollection',
    features: trailFeatures
  });

  const tracked = points.find(point =>
    point.live && point.accuracy && (!detailsOnlyForSelectedPoint || (point.uid || point.name) === selectedPointUid)
  );
  mbMap.getSource('olive-accuracy-source')?.setData(buildAccuracyGeoJson(tracked));

  updateOwnHeadingCones();

  const followTargetPresent = followEnabled && followUid &&
    points.some(point => (point.uid || point.name) === followUid);
  if ((moveCamera || firstLocation) && points.length && !followTargetPresent) {
    fitLngLatPoints(points.map(p => [p.longitude, p.latitude]), 14, 44);
  }
  if (followEnabled && !skipFollowSync) window.oliveSetFollow(true, followUid, false, true);
};

window.oliveSetServices = function (services, fit) {
  pendingServicesCall = [services, !!fit];
  if (!mbMap || !styleLoaded) return;
  const list = services || [];
  const active = Object.create(null);
  list.forEach(service => {
    active[service.id] = true;
    const isSaved = !!service.saved;
    const existing = supportMarkers[service.id];
    if (!existing) {
      const el = createServiceDotElement(isSaved);
      const popup = new mapboxgl.Popup({ offset: 14, closeButton: false }).setText(service.name);
      const mbMarker = new mapboxgl.Marker({ element: el, anchor: 'center' })
        .setLngLat([service.longitude, service.latitude])
        .setPopup(popup)
        .addTo(mbMap);
      el.addEventListener('click', function (ev) {
        ev.stopPropagation();
        if (window.OliveSupportSelection) OliveSupportSelection.selected(service.id);
      });
      supportMarkers[service.id] = { mb: mbMarker, el: el, saved: isSaved };
    } else if (existing.saved !== isSaved) {
      existing.saved = isSaved;
      existing.el.firstChild.className = isSaved ? 'olive-service-dot olive-service-saved' : 'olive-service-dot';
    }
  });
  Object.keys(supportMarkers).forEach(id => {
    if (!active[id]) {
      supportMarkers[id].mb.remove();
      delete supportMarkers[id];
    }
  });
  if (fit && list.length) {
    const locations = list.map(service => [service.longitude, service.latitude]);
    points.filter(point => point.own).forEach(point => locations.push([point.longitude, point.latitude]));
    fitLngLatPoints(locations, 14, 48);
  }
};

window.oliveSetRoute = function (coordinates, fitRoute) {
  pendingRouteCall = [coordinates, !!fitRoute];
  const line = coordinates || [];
  activeRouteCoords = line;
  if (!mbMap || !styleLoaded) return;
  const source = mbMap.getSource('olive-route-source');
  if (!source) return;
  if (line.length > 1) {
    source.setData({
      type: 'FeatureCollection',
      features: [{
        type: 'Feature',
        properties: {},
        geometry: {
          type: 'LineString',
          coordinates: line.map(pair => [pair[1], pair[0]])
        }
      }]
    });
    if (!fitRoute) {
      startHeadingCameraLoop();
    } else {
      if (navigatingActive) {
        window.oliveRecenter(true);
      } else if (headingUp && followEnabled) {
        followFocusPending = true;
        startHeadingCameraLoop();
      } else {
        fitLngLatPoints(line.map(pair => [pair[1], pair[0]]), 16, 52);
      }
    }
  } else {
    source.setData({ type: 'FeatureCollection', features: [] });
  }
};

window.oliveSetSelection = function (enabled, latitude, longitude) {
  pendingSelectionCall = [!!enabled, latitude, longitude];
  if (!mbMap || !styleLoaded) return;
  selectionEnabled = !!enabled;
  if (!selectionEnabled) {
    if (selectionMarker) {
      selectionMarker.remove();
      selectionMarker = null;
    }
    return;
  }
  if (Number.isFinite(latitude) && Number.isFinite(longitude) && (latitude !== 0 || longitude !== 0)) {
    if (selectionMarker) {
      selectionMarker.setLngLat([longitude, latitude]);
    } else {
      selectionMarker = new mapboxgl.Marker({ color: '#c52b25', draggable: true })
        .setLngLat([longitude, latitude])
        .addTo(mbMap);
      selectionMarker.on('dragend', function () {
        const ll = selectionMarker.getLngLat();
        window.OliveLocationSelection?.selected(ll.lat, ll.lng);
      });
    }
  }
};

function startMap() {
  if (!token || !token.startsWith('pk.') || !window.mapboxgl?.supported()) {
    reportError();
    return;
  }
  try {
    mbMap = new mapboxgl.Map({
      container: 'map',
      accessToken: token,
      style: currentStyleUrl(),
      center: hasStart ? [startLng, startLat] : [-113.4938, 53.5461],
      zoom: hasStart ? 14 : 12,
      minZoom: 1,
      maxZoom: 19,
      projection: 'mercator',
      interactive: true,
      dragRotate: true,
      touchZoomRotate: true,
      touchPitch: true,
      pitchWithRotate: true,
      maxPitch: 60,
      attributionControl: false,
      performanceMetricsCollection: false
    });
    // Mapbox requires its logo and attribution to stay visible; both sit in the bottom left corner.
    mbMap.addControl(new mapboxgl.AttributionControl(), 'bottom-left');
  } catch (_) {
    reportError();
    return;
  }

  const timeout = setTimeout(reportError, 14000);
  let viewportReportTimer = 0;
  let revealed = false;

  // Shows the map as soon as its style can draw, without waiting for every tile.
  function revealMap() {
    if (revealed) return;
    revealed = true;
    clearTimeout(timeout);
    mapReady = true;
    mapEl.style.visibility = 'visible';
    document.title = 'olive-map-ready';
  }

  function onUserCameraGesture(ev) {
    if (!ev || !ev.originalEvent) return;
    pendingMove = null;
    cameraEaseUntil = 0;
    if (followEnabled || headingUp) {
      followEnabled = false;
      followCloseMode = false;
      followFocusPending = false;
      headingUp = false;
      pendingHeadingCall = [userHeadingDeg, false, navigatingActive];
      stopHeadingCameraLoop();
      window.OliveMapCamera?.onUserGesture();
    }
  }

  mbMap.on('dragstart', onUserCameraGesture);
  mbMap.on('rotatestart', onUserCameraGesture);
  mbMap.on('pitchstart', onUserCameraGesture);
  mbMap.on('rotate', function () {
    updateOwnHeadingCones();
    const b = mbMap.getBearing();
    if (Math.abs(shortestDelta(lastReportedBearing, b)) >= 0.5) {
      lastReportedBearing = b;
      window.OliveMapCamera?.onBearingChanged(b);
    }
  });
  mbMap.on('zoomend', function () {
    Object.values(markers).forEach(marker => {
      if (marker._olivePoint && marker._el?.firstChild) {
        styleDotElement(marker._el.firstChild, marker._olivePoint);
      }
    });
  });
  mbMap.on('moveend', function () {
    if (!window.OliveMapViewport) return;
    clearTimeout(viewportReportTimer);
    viewportReportTimer = setTimeout(window.oliveReportMapCenter, 150);
  });
  mbMap.on('click', function (ev) {
    if (!selectionEnabled) return;
    window.oliveSetSelection(true, ev.lngLat.lat, ev.lngLat.lng);
    window.OliveLocationSelection?.selected(ev.lngLat.lat, ev.lngLat.lng);
  });
  mbMap.on('webglcontextlost', function () {
    clearTimeout(timeout);
    reportError();
  });

  mbMap.on('style.load', function () {
    styleLoaded = true;
    const empty = { type: 'FeatureCollection', features: [] };
    if (!mbMap.getSource('olive-accuracy-source')) {
      mbMap.addSource('olive-accuracy-source', { type: 'geojson', data: empty });
      mbMap.addLayer({
        id: 'olive-accuracy-fill',
        type: 'fill',
        source: 'olive-accuracy-source',
        paint: {
          'fill-color': ['get', 'color'],
          'fill-opacity': 0.14,
          'fill-emissive-strength': darkTheme ? 1 : 0
        }
      });
      mbMap.addLayer({
        id: 'olive-accuracy-stroke',
        type: 'line',
        source: 'olive-accuracy-source',
        paint: {
          'line-color': ['get', 'color'],
          'line-width': 1.5,
          'line-opacity': 0.6,
          'line-emissive-strength': darkTheme ? 1 : 0
        }
      });
    }
    if (!mbMap.getSource('olive-trails-source')) {
      mbMap.addSource('olive-trails-source', { type: 'geojson', data: empty });
      mbMap.addLayer({
        id: 'olive-trails-layer',
        type: 'line',
        source: 'olive-trails-source',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: {
          'line-color': ['get', 'color'],
          'line-width': 4,
          'line-opacity': 0.78,
          'line-emissive-strength': darkTheme ? 1 : 0
        }
      });
    }
    if (!mbMap.getSource('olive-route-source')) {
      mbMap.addSource('olive-route-source', { type: 'geojson', data: empty });
      if (darkTheme) {
        mbMap.addLayer({
          id: 'olive-route-glow',
          type: 'line',
          source: 'olive-route-source',
          layout: { 'line-cap': 'round', 'line-join': 'round' },
          paint: {
            'line-color': '#7DD3FC',
            'line-width': 16,
            'line-opacity': 0.32,
            'line-emissive-strength': 1
          }
        });
      }
      mbMap.addLayer({
        id: 'olive-route-casing',
        type: 'line',
        source: 'olive-route-source',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: {
          'line-color': darkTheme ? '#0C4A6E' : '#0d47a1',
          'line-width': darkTheme ? 10.5 : 9,
          'line-opacity': darkTheme ? 0.95 : 0.9,
          'line-emissive-strength': darkTheme ? 0.9 : 0
        }
      });
      mbMap.addLayer({
        id: 'olive-route-line',
        type: 'line',
        source: 'olive-route-source',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: {
          'line-color': darkTheme ? '#7DD3FC' : '#1a73e8',
          'line-width': darkTheme ? 7 : 5.5,
          'line-opacity': darkTheme ? 1.0 : 0.95,
          'line-emissive-strength': darkTheme ? 1 : 0
        }
      });
    }

    if (pendingPointsCall) window.oliveSetPoints(...pendingPointsCall);
    if (pendingServicesCall) window.oliveSetServices(...pendingServicesCall);
    if (pendingRouteCall) window.oliveSetRoute(...pendingRouteCall);
    if (pendingSelectionCall) window.oliveSetSelection(...pendingSelectionCall);
    if (pendingFollowCall) window.oliveSetFollow(pendingFollowCall.enabled, pendingFollowCall.uid, pendingFollowCall.focusClose);
    if (pendingHeadingCall) window.oliveSetHeading(...pendingHeadingCall);
    revealMap();
  });

  mbMap.once('idle', revealMap);
}

startMap();
