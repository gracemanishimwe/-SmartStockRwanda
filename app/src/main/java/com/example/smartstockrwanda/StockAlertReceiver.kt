package com.example.smartstockrwanda

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver as AndroidBroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Sends daily expiry and low-stock reminders using the products stored locally by SmartStock. */
class StockAlertReceiver : AndroidBroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            scheduleDaily(context)
        } else {
            checkAndNotify(context)
        }
    }

    companion object {
        private const val CHANNEL_ID = "smartstock_inventory_alerts"
        private const val CHANNEL_NAME = "Inventory alerts"
        private const val ALARM_REQUEST_CODE = 6401
        private const val EXPIRY_NOTIFICATION_ID = 6402
        private const val RESTOCK_NOTIFICATION_ID = 6403

        fun scheduleDaily(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, StockAlertReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
            )
            val nextRun = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                nextRun.timeInMillis,
                AlarmManager.INTERVAL_DAY,
                pendingIntent
            )
        }

        fun checkAndNotify(context: Context) {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Reminders for products close to expiry and products that need restocking."
                    }
                )
            }

            val preferences = context.getSharedPreferences("smartstock_local", Context.MODE_PRIVATE)
            val products = try {
                JSONArray(preferences.getString("products", "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }

            val today = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val expiryItems = mutableListOf<String>()
            val expirySignatureItems = mutableListOf<String>()
            val restockItems = mutableListOf<String>()
            val restockSignatureItems = mutableListOf<String>()

            for (index in 0 until products.length()) {
                val item = products.optJSONObject(index) ?: continue
                val name = item.optString("name", "Product")
                val quantity = item.optInt("quantity", 0)
                val minimum = item.optInt("minimum", 0)
                val active = item.optBoolean("active", true)
                val id = item.optString("id", name)
                if (!active) continue

                if (quantity > 0) {
                    val expiry = parseExpiry(item.optString("expiry", ""))
                    if (expiry != null) {
                        val expiryCalendar = Calendar.getInstance().apply {
                            time = expiry
                            set(Calendar.HOUR_OF_DAY, 0)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        val days = ((expiryCalendar.timeInMillis - today.timeInMillis) / 86400000L).toInt()
                        if (days in 1..7) {
                            expiryItems.add("$name ($days day${if (days == 1) "" else "s"} left)")
                            expirySignatureItems.add("$id:$days:$quantity")
                        }
                    }
                }

                if (quantity <= minimum) {
                    restockItems.add("$name ($quantity left; minimum $minimum)")
                    restockSignatureItems.add("$id:$quantity:$minimum")
                }
            }

            val expirySignature = expirySignatureItems.sorted().joinToString("|")
            val previousExpirySignature = preferences.getString("expiryAlertSignature", "") ?: ""
            if (expiryItems.isNotEmpty() && expirySignature != previousExpirySignature) {
                postNotification(
                    context,
                    manager,
                    EXPIRY_NOTIFICATION_ID,
                    "Products nearing expiry",
                    expiryItems.joinToString(", "),
                    "Check these products and sell them safely before their expiry dates."
                )
            }
            preferences.edit().putString("expiryAlertSignature", expirySignature).apply()

            val restockSignature = restockSignatureItems.sorted().joinToString("|")
            val previousRestockSignature = preferences.getString("restockAlertSignature", "") ?: ""
            if (restockItems.isNotEmpty() && restockSignature != previousRestockSignature) {
                postNotification(
                    context,
                    manager,
                    RESTOCK_NOTIFICATION_ID,
                    "Stock needs restocking",
                    restockItems.joinToString(", "),
                    "Open SmartStock and record a stock-in to replenish these products."
                )
            }
            preferences.edit().putString("restockAlertSignature", restockSignature).apply()
        }

        private fun postNotification(
            context: Context,
            manager: NotificationManager,
            id: Int,
            title: String,
            shortText: String,
            expandedText: String
        ) {
            val openAppIntent = Intent(context, MainActivity::class.java)
            val contentIntent = PendingIntent.getActivity(
                context,
                id,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
            )
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                Notification.Builder(context)
            }
            val notification = builder
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(shortText)
                .setStyle(Notification.BigTextStyle().bigText("$shortText. $expandedText"))
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build()
            manager.notify(id, notification)
        }

        private fun parseExpiry(value: String): Date? {
            if (!value.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return null
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val position = ParsePosition(0)
            val date = format.parse(value, position) ?: return null
            return if (position.index == value.length && format.format(date) == value) date else null
        }

        private fun immutableFlag(): Int =
            if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
    }
}
