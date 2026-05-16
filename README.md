# Notification Sync - Android P2P Notification Forwarding

A lightweight Kotlin Android app that syncs notifications between two devices over the internet using MQTT - **no backend server required**.

## How It Works

1. **Primary Device** - Receives and displays notifications from the secondary device
2. **Secondary Device** - Captures all notifications and forwards them to the primary device

Devices pair using a unique code and communicate via a free MQTT broker (HiveMQ). Data is only stored locally on the primary device using Room database.

## Features

- Global internet support (works on any network - WiFi, mobile data, etc.)
- No backend server needed - uses MQTT protocol for P2P messaging
- Unique pairing code system for device linking
- Local-only storage using Room database (no cloud data)
- Foreground service for persistent connection
- Material 3 UI with dynamic theming
- Supports Android 7.0 (API 24) to Android 15+ (API 35)
- Ultra lightweight - APK under 15 MB (debug), even smaller in release

## Architecture

```
Secondary Device                    Primary Device
+-----------------------+          +-----------------------+
| NotificationListener  |          |     Room Database     |
|    Service            |          |  (local storage only) |
|         |             |          |         ^             |
|         v             |          |         |             |
| SyncForegroundService |--MQTT--->| SyncForegroundService |
|  (MQTT Publisher)     | Internet |  (MQTT Subscriber)    |
+-----------------------+          +-----------------------+
```

## Setup

### Prerequisites
- Android Studio Arctic Fox or later
- Android SDK 35
- JDK 17

### Build
```bash
./gradlew assembleDebug
```

### Usage
1. Install the app on both devices
2. On the **Primary** device: Select "Primary" role and generate a pairing code
3. On the **Secondary** device: Select "Secondary" role and enter the pairing code
4. On the **Secondary** device: Grant notification access in Settings
5. Notifications from the secondary device will now appear on the primary device

## Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3
- **Database**: Room (local only)
- **Networking**: Eclipse Paho MQTT (global P2P via HiveMQ broker)
- **Architecture**: MVVM with StateFlow
- **Min SDK**: 24 (Android 7.0)
- **Target SDK**: 35 (Android 15)
