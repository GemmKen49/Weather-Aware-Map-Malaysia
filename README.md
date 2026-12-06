# RainRoute

A personal, offline-first, rain-aware navigation app for Peninsular (West) Malaysia.

## First-time setup (browser only)

1. Create a **private** GitHub repository with a `main` branch.
2. Create a fine-grained personal access token limited to this repository, with **Contents: Read and write** and **Workflows: Read and write**.
3. Repository **Settings > Secrets and variables > Actions**: add `PUSH_TOKEN` (the token) and `SIGNING_PASSWORD` (a new password, 12+ characters).
4. **Add file > Create new file**, name it `.github/workflows/unzip-push.yml`, paste the contents of that file, and commit.
5. **Add file > Upload files**, upload `RainRoute.zip` (keep that exact name), and commit.
6. **Actions > Create signing key > Run workflow**. Download the artifact, and save the text inside as a secret named `KEYSTORE_BASE64`. Delete the downloaded file afterwards, or keep it somewhere safe as your key backup.
7. **Actions > Build APK > Run workflow**. Install `RainRoute.apk` from the `latest-apk` release.
8. **Actions > Build offline data > Run workflow**. Download the four files from the `offline-data` release over Wi-Fi.
9. In the app: **Settings > Import a data file**, once per file.

For later updates, upload a new `RainRoute.zip`. **The repository becomes an exact copy of the ZIP**, so edits made directly on GitHub are overwritten.

## Using it

- Search by place name: results come from your saved places and the offline index. **Search online** (Photon) is used only when tapped.
- Add the RainRoute weather widget from your home screen. It refreshes about hourly for the last position the app saw.
- Map colours: orange is expressway, yellow is main road, white is local street.
- Long-press the map to drop a pin, then Route, Save or Start here.
- Paste coordinates, plus codes or Google Maps links in the search box, or share them to RainRoute from WhatsApp or Maps. Short links (`maps.app.goo.gl`) need internet once.
- Check rain before leaving, or Start trip for voice guidance and rain alerts with the screen off.
- Places live only on your phone. Use **Places > Back up** now and then.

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
- LRT/MRT times assume a 5 minute wait per boarding and ignore service hours. KTM Komuter is not included.
- GPS is unreliable underground.
- Offline search matches names in OpenStreetMap, not full street addresses. Missing places can be saved by hand.
- Offline data is a snapshot. Rebuild it every few months.

## Data credits

OpenStreetMap contributors (ODbL), Protomaps, Geofabrik, Valhalla and valhalla-mobile, MapLibre, MET Malaysia via data.gov.my, Prasarana GTFS, Open-Meteo (CC BY 4.0, non-commercial), RainViewer (personal use), Noto Sans (OFL).
