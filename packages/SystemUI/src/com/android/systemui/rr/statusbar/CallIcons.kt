/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.statusbar

import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.ims.ui.viewmodel.ImsIconSet

object CallIcons {
    const val STYLE = "status_bar_call_icon"

    @JvmField
    val VOLTE =
        listOf(
            ImsIconSet(R.drawable.ic_nk_volte, R.drawable.ic_nk_volte1, R.drawable.ic_nk_volte2, R.drawable.ic_nk_volte12),
            ImsIconSet(R.drawable.ic_call_hyperos_volte, R.drawable.ic_call_hyperos_volte1, R.drawable.ic_call_hyperos_volte2, R.drawable.ic_call_hyperos_volte12),
            ImsIconSet(R.drawable.ic_call_hyperos_text_volte, R.drawable.ic_call_hyperos_text_volte1, R.drawable.ic_call_hyperos_text_volte2, R.drawable.ic_call_hyperos_text_volte12),
            ImsIconSet(R.drawable.ic_call_originos_hd_volte, R.drawable.ic_call_originos_hd_volte1, R.drawable.ic_call_originos_hd_volte2, R.drawable.ic_call_originos_hd_volte12),
            ImsIconSet(R.drawable.ic_call_originos_text_volte, R.drawable.ic_call_originos_text_volte1, R.drawable.ic_call_originos_text_volte2, R.drawable.ic_call_originos_text_volte12),
            ImsIconSet(R.drawable.ic_call_google_volte, R.drawable.ic_call_google_volte1, R.drawable.ic_call_google_volte2, R.drawable.ic_call_google_volte12),
            ImsIconSet(R.drawable.ic_call_handset_volte, R.drawable.ic_call_handset_volte1, R.drawable.ic_call_handset_volte2, R.drawable.ic_call_handset_volte12),
            ImsIconSet(R.drawable.ic_call_sim_card_volte, R.drawable.ic_call_sim_card_volte1, R.drawable.ic_call_sim_card_volte2, R.drawable.ic_call_sim_card_volte12),
            ImsIconSet(R.drawable.ic_call_twin_bar_volte, R.drawable.ic_call_twin_bar_volte1, R.drawable.ic_call_twin_bar_volte2, R.drawable.ic_call_twin_bar_volte12),
        )

    @JvmField
    val VOWIFI =
        listOf(
            ImsIconSet(R.drawable.ic_nk_vowifi, R.drawable.ic_nk_vowifi1, R.drawable.ic_nk_vowifi2, R.drawable.ic_nk_vowifi12),
            ImsIconSet(R.drawable.ic_call_hyperos_vowifi, R.drawable.ic_call_hyperos_vowifi1, R.drawable.ic_call_hyperos_vowifi2, R.drawable.ic_call_hyperos_vowifi12),
            ImsIconSet(R.drawable.ic_call_hyperos_text_vowifi, R.drawable.ic_call_hyperos_text_vowifi1, R.drawable.ic_call_hyperos_text_vowifi2, R.drawable.ic_call_hyperos_text_vowifi12),
            ImsIconSet(R.drawable.ic_call_originos_hd_vowifi, R.drawable.ic_call_originos_hd_vowifi1, R.drawable.ic_call_originos_hd_vowifi2, R.drawable.ic_call_originos_hd_vowifi12),
            ImsIconSet(R.drawable.ic_call_originos_hd_vowifi, R.drawable.ic_call_originos_hd_vowifi1, R.drawable.ic_call_originos_hd_vowifi2, R.drawable.ic_call_originos_hd_vowifi12),
            ImsIconSet(R.drawable.ic_call_google_vowifi, R.drawable.ic_call_google_vowifi1, R.drawable.ic_call_google_vowifi2, R.drawable.ic_call_google_vowifi12),
            ImsIconSet(R.drawable.ic_call_handset_vowifi, R.drawable.ic_call_handset_vowifi1, R.drawable.ic_call_handset_vowifi2, R.drawable.ic_call_handset_vowifi12),
            ImsIconSet(R.drawable.ic_call_sim_card_vowifi, R.drawable.ic_call_sim_card_vowifi1, R.drawable.ic_call_sim_card_vowifi2, R.drawable.ic_call_sim_card_vowifi12),
            ImsIconSet(R.drawable.ic_call_twin_bar_vowifi, R.drawable.ic_call_twin_bar_vowifi1, R.drawable.ic_call_twin_bar_vowifi2, R.drawable.ic_call_twin_bar_vowifi12),
        )

    @JvmField
    val VONR =
        listOf(
            ImsIconSet(R.drawable.ic_nk_vonr, R.drawable.ic_nk_vonr1, R.drawable.ic_nk_vonr2, R.drawable.ic_nk_vonr12),
            ImsIconSet(R.drawable.ic_call_hyperos_vonr, R.drawable.ic_call_hyperos_vonr1, R.drawable.ic_call_hyperos_vonr2, R.drawable.ic_call_hyperos_vonr12),
            ImsIconSet(R.drawable.ic_call_hyperos_text_vonr, R.drawable.ic_call_hyperos_text_vonr1, R.drawable.ic_call_hyperos_text_vonr2, R.drawable.ic_call_hyperos_text_vonr12),
            ImsIconSet(R.drawable.ic_call_originos_hd_vonr, R.drawable.ic_call_originos_hd_vonr1, R.drawable.ic_call_originos_hd_vonr2, R.drawable.ic_call_originos_hd_vonr12),
            ImsIconSet(R.drawable.ic_call_originos_text_vonr, R.drawable.ic_call_originos_text_vonr1, R.drawable.ic_call_originos_text_vonr2, R.drawable.ic_call_originos_text_vonr12),
            ImsIconSet(R.drawable.ic_call_google_vonr, R.drawable.ic_call_google_vonr1, R.drawable.ic_call_google_vonr2, R.drawable.ic_call_google_vonr12),
            ImsIconSet(R.drawable.ic_call_handset_vonr, R.drawable.ic_call_handset_vonr1, R.drawable.ic_call_handset_vonr2, R.drawable.ic_call_handset_vonr12),
            ImsIconSet(R.drawable.ic_call_sim_card_vonr, R.drawable.ic_call_sim_card_vonr1, R.drawable.ic_call_sim_card_vonr2, R.drawable.ic_call_sim_card_vonr12),
            ImsIconSet(R.drawable.ic_call_twin_bar_vonr, R.drawable.ic_call_twin_bar_vonr1, R.drawable.ic_call_twin_bar_vonr2, R.drawable.ic_call_twin_bar_vonr12),
        )
}
