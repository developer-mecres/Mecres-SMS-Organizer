package com.mecres.smsorganizer

import android.content.Context
import com.mecres.smsorganizer.telephony.Sim
import com.mecres.smsorganizer.telephony.SimChoice
import com.mecres.smsorganizer.telephony.SimChooser
import com.mecres.smsorganizer.telephony.Sims
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Asks which SIM when there are two or more, then runs the send. */
class SimGate(private val context: Context) {
    private val prompt = MutableStateFlow<List<Sim>?>(null)
    val pending: StateFlow<List<Sim>?> = prompt
    private var action: ((Int?) -> Unit)? = null

    fun run(send: (Int?) -> Unit) {
        val sims = Sims.active(context)
        when (val choice = SimChooser.choose(sims.map { it.subId }, null)) {
            SimChoice.SystemDefault -> send(null)
            is SimChoice.Use -> send(choice.subscriptionId)
            SimChoice.Ask -> { action = send; prompt.value = sims }
        }
    }

    fun pick(subId: Int) {
        val send = action
        dismiss()
        send?.invoke(subId)
    }

    fun dismiss() {
        action = null
        prompt.value = null
    }
}
