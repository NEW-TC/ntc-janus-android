package org.linhome.utils

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.linphone.mediastream.Log

/**
 * Помощник «Работа в фоне»: на прошивках с агрессивной экономией (Xiaomi/MIUI, Huawei/Honor, OPPO/Realme, Vivo и др.)
 * без автозапуска и разрешений «в фоне» push не будит приложение и звонок не показывается.
 * Диалог ведёт пользователя на нужные экраны настроек. Показывается один раз после настройки аккаунта и по кнопке
 * «Работа в фоне» на экране «Мой аккаунт».
 */
object BackgroundSettings {

    private const val PREFS = "ntc_background"
    private const val KEY_SHOWN = "dialog_shown"

    private val manufacturer = Build.MANUFACTURER.lowercase()

    private val oemWithAutostart = listOf("xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme", "vivo", "iqoo", "meizu", "asus", "letv", "oneplus", "infinix", "tecno", "itel", "transsion")

    /** Нужен ли такой телефону автоматический показ диалога. */
    fun isRestrictiveOem(): Boolean = oemWithAutostart.any { manufacturer.contains(it) }

    /** Показать диалог один раз (для «агрессивных» прошивок). */
    fun promptOnce(activity: Activity) {
        if (!isRestrictiveOem()) return
        val prefs = activity.getSharedPreferences(PREFS, 0)
        if (prefs.getBoolean(KEY_SHOWN, false)) return
        prefs.edit().putBoolean(KEY_SHOWN, true).apply()
        showDialog(activity)
    }

    fun showDialog(activity: Activity) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (autostartIntents().isNotEmpty())
            items.add((if (isHonor()) "Запуск приложений (см. подсказку выше)" else if (isTranssion()) "Управление автозапуском: включите «НТК Привратник»" else "Автозапуск приложения") to { openFirst(activity, autostartIntents()) })
        if (isXiaomi())
            items.add("Права: всплывающие окна и экран блокировки" to { openFirst(activity, listOf(miuiPermissionEditor(activity))) })
        if (isXiaomi()) {
            // MIUI: экран «Батарея» самого приложения (режим «Нет ограничений»); общий список оптимизации там пуст
            items.add("Батарея приложения: выберите «Нет ограничений»" to { openFirst(activity, listOf(miuiBattery(activity), appDetails(activity))) })
        } else if (manufacturer.contains("samsung")) {
            items.add("Экономия батареи: выберите «Не ограничивать»" to { openFirst(activity, listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) })
        }
        // На большинстве прошивок режим батареи приложения и микрофон переключаются на странице приложения
        items.add((if (isXiaomi() || manufacturer.contains("samsung")) "Настройки приложения" else "Настройки приложения: Батарея → «Без ограничений», Микрофон → «Разрешить»") to { openFirst(activity, listOf(appDetails(activity))) })

        // RuStore доставляет push-звонки: если система его выгружает, звонок не придёт даже при наших настройках
        if (isRestrictiveOem()) {
            items.add("RuStore: те же настройки (автозапуск, батарея «Без ограничений»)" to {
                val rustore = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:ru.vk.store"))
                openFirst(activity, if (isXiaomi()) listOf(miuiBatteryFor(activity, "ru.vk.store", "RuStore"), rustore) else listOf(rustore))
            })
        }

        // Список (setItems) не показывается, если задан setMessage: объяснение выводим в собственном заголовке
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val header = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad, pad, (8 * density).toInt())
            addView(android.widget.TextView(activity).apply {
                text = "Работа в фоне"
                textSize = 20f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(android.widget.TextView(activity).apply {
                text = "Чтобы звонки с вызывной панели приходили, когда приложение закрыто, на этом телефоне нужно разрешить автозапуск и работу в фоне. Выберите настройку:" +
                    (if (isRestrictiveOem()) "\n\nВажно: те же настройки (автозапуск и батарея «Без ограничений») нужно включить и для RuStore: он доставляет звонки на телефон." else "") +
                    (if (isHonor()) "\n\nHonor: Настройки → Батарея → Запуск приложений → «НТК Привратник»: отключите «Управлять автоматически» и включите «Автозапуск», «Косвенный запуск» и «Работа в фоне»." else "")
                textSize = 15f
                setPadding(0, (10 * density).toInt(), 0, 0)
            })
        }
        AlertDialog.Builder(activity)
            .setCustomTitle(header)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun autostartIntents(): List<Intent> = when {
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> listOf(
            component("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        manufacturer.contains("honor") -> listOf(
            // MagicOS: «Запуск приложений» (если имена экранов не совпали, откроется общий экран батареи)
            component("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            component("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        )
        manufacturer.contains("huawei") -> listOf(
            component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity")
        )
        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> listOf(
            component("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            component("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
        )
        manufacturer.contains("infinix") || manufacturer.contains("tecno") || manufacturer.contains("itel") || manufacturer.contains("transsion") -> listOf(
            // HiOS/XOS: «Менеджер телефона» → «Управление автозапуском» (проверено на Infinix X6517, Android 12)
            component("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")
        )
        manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> listOf(
            component("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
        )
        else -> emptyList()
    }

    private fun isTranssion() = manufacturer.contains("infinix") || manufacturer.contains("tecno") || manufacturer.contains("itel") || manufacturer.contains("transsion")

    private fun isHonor() = manufacturer.contains("honor")

    private fun isXiaomi() = manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco")

    private fun miuiBattery(activity: Activity) =
        miuiBatteryFor(activity, activity.packageName, activity.applicationInfo.loadLabel(activity.packageManager).toString())

    private fun miuiBatteryFor(activity: Activity, pkg: String, label: String) =
        Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
            .putExtra("package_name", pkg)
            .putExtra("package_label", label)

    private fun component(pkg: String, cls: String) = Intent().setComponent(ComponentName(pkg, cls))

    private fun miuiPermissionEditor(activity: Activity) =
        Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", activity.packageName)

    private fun appDetails(activity: Activity) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))

    /** Открыть первый доступный экран из списка; если ни один не открылся, показать сведения о приложении. */
    private fun openFirst(activity: Activity, intents: List<Intent>) {
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w("[Background Settings] не удалось открыть $intent: $e")
            }
        }
        try {
            activity.startActivity(appDetails(activity))
        } catch (e: Exception) {
            Log.e("[Background Settings] нет доступных экранов настроек: $e")
        }
    }
}
