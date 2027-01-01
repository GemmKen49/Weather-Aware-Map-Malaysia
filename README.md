# RainRoute

A personal, offline-first, rain-aware navigation app for Peninsular (West) Malaysia.

## First-time setup (browser only)

1. Create a **private** GitHub repository with a `main` branch.
2. Create a fine-grained personal access token limited to this repository, with **Contents: Read and write** and **Workflows: Read and write**.
3. Repository **Settings > Secrets and variables > Actions**: add `PUSH_TOKEN` (the token) and `SIGNING_PASSWORD` (a new password, 12+ characters).
4. **Add file > Create new file**, name it `.github/workflows/unzip-push.yml`, paste the contents of that file, and commit.
5. **Add file > Upload files**, upload `RainRoute.zip` (keep that exact name), and commit.
6. **Actions > Create signing key > Run workflow**. Download the artifact, and save the text inside as a secret named `KEYSTORE_BASE64`. Delete the downloaded file afterwards, or keep it somewhere safe as your key backup.
7. **Actions > Build APK > Run workflow**. Install `RainRoute.apk` (the optimised release build) from the `latest-apk` release. `RainRoute-debug.apk` is the same app as a debug build, signed with the same key: if the release build ever misbehaves, install that one over it.
8. Run the data workflows you need from **Actions**: **Build offline map data**, **Build offline routing data**, **Build offline search data**, **Build offline LRT and MRT data**, **Build offline elevation data** and **Build offline speed limit data**. Each one rebuilds only its own file, so you can refresh one without the others. Download the files from the `offline-data` release over Wi-Fi.
9. In the app: **Settings > Import a data file**, once per file.

For later updates, upload a new `RainRoute.zip`. **The repository becomes an exact copy of the ZIP**, so edits made directly on GitHub are overwritten.

## Using it

- Search results show the address when there is one. The offline index (rebuild it with **Build offline search data**) includes OpenStreetMap address tags, so you can also search by street address; older index files still work, just without addresses. Online results (Photon) include the address too.
- Search by place name: results come from your saved places and the offline index. **Search online** (Photon) is used only when tapped.
- Add the RainRoute weather widget from your home screen. It refreshes about hourly for the last position the app saw.
- Map colours: orange is expressway, yellow is main road, white is local street.
- Tap a saved pin (or long-press the map to drop one) to see its name, coordinates and notes. Use **Hide** to shrink the card. **Share** sends a Google Maps link, an OpenStreetMap link or plain coordinates.
- **Route** opens the route panel. From fills in with GPS when available. **Pick on map** hides the panel: hold on the map to choose the spot, or tap **Saved places**. Add stops, pick Walk, Car, Motorcycle or Bicycle, and optionally **Use LRT/MRT** (drive or cycle to the nearest station, ride, then walk; with Walk it is walk, ride, walk).
- The route line turns yellow, orange or red where rain is detected or forecast, after you tap Check rain or during a trip.
- During a trip you also get a notification for each MET Malaysia warning that names a state ticked on the Weather page.
- **Weather location**: on the Weather page tap Change to use a saved place, a spot on the map or typed coordinates. It shows as a purple pin on the map (replacing the saved place's green pin), and GPS is used again when you remove it.
- Weather shows wind direction, gusts, pressure, cloud cover, visibility, UV, rain totals, sunrise and sunset, and air quality (US AQI with pollutants; a model estimate, not a ground station). Air quality is one extra request made with each weather refresh.
- Weather also has: a "rain soon" line (hourly forecast, not a minute-by-minute nowcast), the last 24 hours of rain, heat index, sunrise/sunset, golden hour and moon phase, MET warnings tagged Flood, Heat, Rain and storms, or Wind and sea, and hourly bars coloured like the route (yellow, orange, red).
- Haze alerts: a notification when air quality goes above 100. It is checked whenever weather refreshes (app open, a widget on the home screen, or a trip) and can be turned off in Settings.
- Route panel: "Along the route" shows the temperature and wind range, and "Weather at each stop" lists rain, temperature and wind per sample point.
- The weather for the last 5 places you looked at is kept, so it still opens offline.
- Compass tab shows the wind direction and speed, with an arrow for where the wind blows relative to the way the phone points.
- The home screen widget is resizable. Taller widgets add wind, air quality and UV, then the rain outlook, then the next hours; wider ones show more days (up to 7).
- Buttons and tabs use flat single-colour icons. The weather condition pictures (sun, cloud) are still emoji.
- Tap any weather detail (temperature, humidity, heat index, wind, pressure, cloud cover, visibility, UV, rain, air quality, sun, moon) to open a full page with its graph and a plain explanation. The weather page itself has no graphs.
- Graphs have labelled x and y axes. Tap, drag or hover over a graph to read the value at that point.
- On the Weather page the **Details** card sits below the MET Malaysia forecast and is collapsed until tapped. It has two columns; related figures share one tile (wind and gusts, UV now and today, rain now and today, feels like and heat index).
- The Weather top bar (place, update time, weather location with **Change**, Refresh) stays at the top while the page scrolls.
- Every detail has its own flat icon. A quiet animation behind the weather page follows the current weather (sun, stars, soft clouds, rain, storm, fog; there is no snow); turn it off in Settings.
- Settings is grouped into collapsible sections: Navigation, Alerts, Weather page, Home screen widget, and Data and storage.
- **Card opacity** (Settings > Weather page, a slider from 0 to 100% in 5% steps, default 30%) makes the cards and the top bar on the weather page see-through over the animation.
- Graphs and the hourly strip show one whole day (midnight to midnight). Tabs switch between Yesterday, Today, Tomorrow and the weekday names (up to six days ahead).
- The hourly strip on Today has a soft highlight at the current time that moves with the strip and updates each minute (not while you are scrolling). Tap Today again to jump back to now. On other days the numbers above each graph show that day's average (the total for rain), and a note says which. Day tabs only appear for days that have data, and graphs and the strip run to 24:00 (the next day's midnight, marked Next day). Air quality pollutants follow the day too, once the weather has refreshed after this update.
- A rain chance alert (Settings > Alerts, from 30 to 90%, default 50%) notifies once when the next 3 hours reach the limit, using fresh forecasts only.
- The keyboard floats over the app instead of pushing it up; only the search results shrink to stay clear of it. MET warning states are set in Settings > Weather page.
- What is saved for offline use: the forecast from yesterday to six days ahead (hourly and daily) and air quality from yesterday to four days ahead, for the last 5 places you looked at; the MET state forecast (refreshed after 6 hours) and warnings; your places; and the offline map, routing, search and rail files. Radar and online search are never saved.
- Scroll positions on Places, Weather and Settings, which sections are open, and the search text and results are kept while the app is open and reset when you close it.
- The search button stretches into the search bar and a ✕ closes it.
- The widget can show a graph of today (midnight to midnight) (temperature, rain chance, wind and gusts, air quality or UV) when it is tall enough, plus a humidity, pressure and visibility line. Android widgets cannot scroll sideways, so the widget fills its space with more sections as it grows; very tall ones get slightly larger text.
- Settings has a Home screen widget editor: colours, text size, and which sections show, with a live preview.
- Search on the map is a single magnifying glass button.
- Tabs, left to right: Compass, Places, Map, Weather, Settings.
- Search is a button at the top left of the map; tap it to expand and **Minimize** to tuck it away. The scale bar sits on the panel at the bottom right, beside the compass.
- While a route or trip is active the map shows only the route panel, the compass and the bottom bar. **Hide** shrinks the panel to one line and **Clear** (or **Stop trip**) sits beside it.
- The compass on the map (bottom centre) is also the "me" button. The first tap turns the map north-up; the next tap centres on you and turns the map the way you face (its little arrow lights up while following). Dragging, pinching or rotating the map stops the following, and a tap resumes it. The compass shows no marker; it only turns with the map. The Compass tab can point at north or at your selected destination.
- "Me" on the map is an arrow turned the way the vehicle or phone faces: the GPS course while moving, the phone's compass when standing still (it copes with a phone held upright in a mount).
- Following from the compass only turns the map. During a trip it also tilts by default, and tapping the scale bar tilts or levels the map at any time. The part of the route already driven turns grey, and turn arrows sit on the road ahead from zoom 13.
- Leaving the route first asks you to turn back (voice and banner). If you carry on away from it for about 15 seconds, or 100 m further, a new route is planned from where you are. Rail trips are never rerouted. After a reroute the road already driven stays grey and joins the new route where the reroute began.
- Paste coordinates, plus codes or Google Maps links in the search box, or share them to RainRoute from WhatsApp or Maps. Short links (`maps.app.goo.gl`) need internet once.
- **Prefer main roads** (Settings, or in the route panel; car and motorcycle, on by default) penalises service roads and extra turns so the route stays on bigger roads. For plain two-point road trips the router also returns up to 3 alternative routes: pick one in the route panel (the others show as grey lines on the map). Starting a trip follows the chosen route.
- Check rain before leaving, or Start trip for voice guidance and rain alerts with the screen off.
- Places live only on your phone. Use **Places > Back up** now and then.

## Tracks, GPX, radar and route extras

- **Record a track:** *Record* on the map (bottom left) saves your GPS track with the screen off, one point at least every 4 m, with altitude and time. Stop it from the map or the notification. If the app or phone dies mid-ride, the unfinished recording is saved as "Recovered ..." the next time the app opens. Tracks live in **Places > Tracks**: show on the map, heights, export as GPX, rename, delete.
- **GPX:** *Import GPX* in Places > Tracks, or open a .gpx file from a file manager or share it to RainRoute. Tracks and routes become saved tracks; stand-alone waypoints become saved places (skipping ones you already have). A planned route can be exported with *Export GPX* in the route panel.
- **Elevation:** *Elevation* in the route panel shows climb, descent and a height graph. With the offline elevation file installed (run **Build offline elevation data**, about 25 MB at the default 90 m spacing, or choose 6 for 180 m and a smaller file) it works with no internet. Without it, the route asks Open-Meteo's elevation service when you press the button (one small request). Recorded tracks use their own GPS altitude and need no internet. Climbing ignores bumps under 3 m.
- **Best time to leave:** in the route panel, compares leaving now with leaving up to 3 hours later using the hourly forecast at points along the route, picks the driest (the earliest if tied, marked with a star) and colours the route for the one you tap. Forecast only: radar is used only for leaving now.
- **Radar:** with the radar layer on (Settings > Navigation) the map has a timeline with Play/Pause and a slider over about 2 hours of past pictures (plus a short forecast when RainViewer provides one). Pictures load as they are first shown, so the first loop uses a little data.
- **Speed:** trips show your GPS speed. For cars and motorcycles the posted limit appears beside it when known (turns the speed red when over). With the offline speed limit file installed (run **Build offline speed limit data**) the limits come from it and no internet is used. Without it they come from OpenStreetMap tags through the Overpass service, fetched about 4 km ahead (a few KB each, retried a minute later when offline). Either way they are only as complete as the map: many roads have no limit tagged, and then nothing is shown. Switch off in Settings > Navigation.

## App size

The build is 64-bit only (arm64-v8a) with the NDK installed so Gradle strips debug symbols from the routing and map libraries; before, it shipped two copies, unstripped. The workflow prints the APK size and its 15 biggest files in the run's summary. Android's "App" size and "Data" size are separate: the offline map, routing and search data live under Data. A lower **Max zoom** in *Build offline map data* (14 is about half of 15, 13 smaller still) is the biggest lever on Data.

## Background refresh

The weather refreshes by itself sharp on the hour (0:00, 1:00, 2:00 ...), updating the widget, the home screen app and the rain and haze alerts. With no internet it simply tries again at the next hour. After the phone restarts, the hours missed while it was off are skipped: one refresh about 3 minutes after boot, then back to the hour. It only runs once you have loaded weather in the app. For on-the-minute timing, allow **Alarms & reminders** for RainRoute in the phone's app settings; without it Android may delay the alarm a few minutes.

Graphs in the app: a finger on a graph reads it without scrolling the page, and today's graphs open on the hour closest to now.

## Weather on my own home screen (IPC)

RainRoute can hand its weather to my launcher (`personal-suite`) so the launcher draws it as its own widget, with day tabs, the hourly strip, graphs and a refresh button, without an Android app widget.

- RainRoute exposes a read-only content provider, authority `com.avesdrop.maps.weather` (the app id plus `.weather`). `call("get")` returns the saved forecast as JSON (no network); `call("refresh")` fetches first (up to about 10 s, still obeying the 30 minute cache) and then returns it. The launcher is told through a `ContentObserver` whenever a newer forecast is saved.
- The provider has **no permission**: the two apps use different signing keys, so a signature permission cannot work. Any app on the phone can read the forecast and the area name. Fine for a personal phone; remove `ipc/WeatherProvider.kt` and its manifest entry to switch it off.
- The JSON is built in `core/WidgetPayload.kt` (version 1; new fields can be added without breaking the launcher). The launcher side is in its repository: Settings > Launcher > Widgets > Add widgets > RainRoute weather.
- The Android widget still works as before. Its extra line (humidity, pressure, visibility, cloud) now wraps to two lines instead of cutting off.

## What needs internet

| Feature | Internet |
|---|---|
| Map, routing, LRT/MRT, saved places, full links, offline place search | No |
| Online place search, local weather, widget | Yes |
| Short links | Once per link |
| Warnings and daily forecast (MET Malaysia, data.gov.my) | Yes, last copy kept |
| Route rain (Open-Meteo hourly forecast, RainViewer radar) | Yes |
| Radar map layer | Yes, off by default |

## Limits

- Rain results are estimates. Radar is coarse (zoom 7, about 1 km per pixel) and only describes the present. The forecast is hourly. Do not rely on it for flood or safety decisions.
- Radar colour-to-intensity mapping is approximate.
- Radar checks only use rain for places you reach within 30 minutes.
- LRT/MRT lines follow real tracks taken from OpenStreetMap when `rail.json` was built by the **Offline data** workflow. A connection whose station can't be matched to track is drawn as a straight line. Run the workflow again and re-import `rail.json` to get track shapes.
- The router cannot plan U-turns at junctions; Prefer main roads only discourages narrow streets. It may return fewer than 3 alternatives, and none when you add stops or use LRT/MRT.
- LRT/MRT times assume a 5 minute wait per boarding and ignore service hours. KTM Komuter is not included.
- GPS is unreliable underground.
- Offline search matches names in OpenStreetMap, not full street addresses. Missing places can be saved by hand.
- Offline data is a snapshot. Rebuild it every few months.

## Data credits

OpenStreetMap contributors (ODbL), Protomaps, Geofabrik, Valhalla and valhalla-mobile, MapLibre, MET Malaysia via data.gov.my, Prasarana GTFS, Open-Meteo (CC BY 4.0, non-commercial), RainViewer (personal use), Noto Sans (OFL).

- **MET warnings:** every new official warning for your chosen states sends a notification (hourly background refresh, and during trips), once each. Switch off in Settings > Alerts. The **Record** button on the map shows only while the GPS is receiving.

## App id and release build
- The installed app id is `com.avesdrop.maps`. It is a different app from the earlier `com.personal.rainroute`: it has its own data, so places, settings and the offline files must be set up again (import them in Settings > Data and storage), and the old app can be uninstalled afterwards. The source code keeps the `com.personal.rainroute` package names, which only name the code.
- `RainRoute.apk` is a release build: R8 shrinks the code and resources, and it is not debuggable. `app/proguard-rules.pro` keeps the map and routing libraries whole because they are called from native code. It is smoother than the debug build, mostly in the Compose screens. The first days can be slower while Android compiles the app in the background (it does this when the phone is idle and charging).
