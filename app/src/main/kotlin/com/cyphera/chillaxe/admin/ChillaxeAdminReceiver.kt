package com.cyphera.chillaxe.admin

import android.app.admin.DeviceAdminReceiver

/**
 * The device-owner admin component. Provision with:
 * adb shell dpm set-device-owner com.cyphera.chillaxe/.admin.ChillaxeAdminReceiver
 */
class ChillaxeAdminReceiver : DeviceAdminReceiver()
