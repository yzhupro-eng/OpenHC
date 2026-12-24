package io.github.gcbond.openhc.input

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.gcbond.openhc.platform.log.Log

/**
 * 车机方向盘语音键的 CarLink/HiCar 广播入口。
 *
 * 车机 keyserver 在短按语音键时会发：
 * - `ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT`（给车机百度语音助手）
 * - `action_steering_wheel_controller_event`，extra `type=4`（给车联/HiCar 方向）
 * 这里监听后一个，转成手机侧 KEYCODE_VOICE_ASSIST。车机自己的百度助手仍会收到前一个广播，
 * 若要只让手机助手响应，需要在车机上另行禁用它；这里不修改系统组件。
 */
class CarVoiceKeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STEERING_WHEEL) return
        val type = intent.getIntExtra(EXTRA_TYPE, -1)
        if (type != TYPE_VOICE) {
            Log.i(TAG, "方向盘事件 type=$type，不是语音键，忽略")
            return
        }
        Log.i(
            TAG,
            "收到方向盘语音键广播：type=$type action=${intent.getIntExtra("ecarx.extra.ECARX_KEY_ACTION_TYPE", -1)} " +
                "event=${intent.getIntExtra("ecarx.extra.ECARX_KEY_EVENT_TYPE", -1)}",
        )
        // 实验：显式广播可以带 test_keycode 试基础键；车机真实按键不带，默认 219。
        val testKey = intent.getIntExtra(EXTRA_TEST_KEYCODE, -1)
        if (testKey > 0) {
            Log.i(TAG, "测试语音助手键：$testKey")
            MediaKeys.voiceAssist(testKey)
        } else {
            MediaKeys.voiceAssist()
        }
    }

    private companion object {
        const val TAG = "OpenHC-VoiceKey"
        const val ACTION_STEERING_WHEEL = "action_steering_wheel_controller_event"
        const val EXTRA_TYPE = "type"
        const val TYPE_VOICE = 4
        const val EXTRA_TEST_KEYCODE = "test_keycode"
    }
}
