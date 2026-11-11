/*
 * Copyright (c) 2010-2020 Belledonne Communications SARL.
 *
 * This file is part of linhome-android
 * (see https://www.linhome.org).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package org.linhome.ui.call

import android.os.Bundle
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import org.linhome.synthetic.activity_call_incoming.view.*
import org.linhome.synthetic.chunk_call_device_icon_or_video.view.*
import org.linhome.LinhomeApplication.Companion.coreContext
import org.linhome.R
import org.linhome.databinding.ActivityCallIncomingBinding
import org.linphone.compatibility.Compatibility
import org.linphone.core.Call
import org.linhome.linphonecore.extensions.extendedAccept


class CallIncomingActivity : CallGenericActivity() {

    lateinit var binding: ActivityCallIncomingBinding
    private lateinit var callViewModel: CallViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Compatibility.setShowWhenLocked(this, true)
        Compatibility.setTurnScreenOn(this, true)
        org.linhome.utils.ScreenWake.wake(this)
        // Не просим снять блокировку: звонок домофона должен приниматься поверх заблокированного экрана без PIN-кода

        binding = DataBindingUtil.setContentView(
            this,
            R.layout.activity_call_incoming
        ) as ActivityCallIncomingBinding
        binding.lifecycleOwner = this

        call?.also {
            callViewModel =
                ViewModelProvider(this, CallViewModelFactory(it))[CallViewModel::class.java]
            binding.callmodel = callViewModel
            callViewModel.callState.observe(this, Observer { callState ->
                when (callState) {
                    Call.State.IncomingEarlyMedia, Call.State.IncomingReceived -> return@Observer
                    else -> finish()
                }
            })
            binding.root.videotogglecollapsed.setOnClickListener {
                coreContext.core.nativeVideoWindowId = binding.root.videofullscreen
                callViewModel.toggleVideoFullScreen()
            }
            binding.root.videotogglefullscreen.setOnClickListener {
                coreContext.core.nativeVideoWindowId = binding.root.videocollapsed
                callViewModel.toggleVideoFullScreen()
            }
            acceptIfRequested(intent, it)
        } ?: finish()
    }

    // «Принять» из уведомления: активность запущена напрямую, принимаем вызов здесь
    private fun acceptIfRequested(intent: android.content.Intent?, c: Call) {
        if (intent?.getBooleanExtra("answer", false) == true &&
            (c.state == Call.State.IncomingReceived || c.state == Call.State.IncomingEarlyMedia)
        ) {
            intent.removeExtra("answer")
            org.linhome.utils.MicDiagnostics.logAccept("кнопка «Принять» в уведомлении (через экран вызова)")
            c.extendedAccept()
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        call?.let { acceptIfRequested(intent, it) }
    }

    override fun onResume() {
        super.onResume()
        coreContext.core.nativeVideoWindowId =
            if (callViewModel.videoFullScreen.value!!) binding.root.videofullscreen else binding.root.videocollapsed
    }

}
