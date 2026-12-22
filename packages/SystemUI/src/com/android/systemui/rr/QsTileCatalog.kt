/*
 * Copyright (C) 2026 Resurrection Remix
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.rr

import android.content.Context
import android.content.res.Resources
import android.provider.Settings
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.panels.data.repository.StockTilesRepository
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigProvider
import java.util.concurrent.Executor
import javax.inject.Inject

/** Publishes the stock tiles as "spec:label string name" for Remixer's sensitive tile picker. */
@SysUISingleton
class QsTileCatalog
@Inject
constructor(
    @Application private val context: Context,
    private val stockTilesRepository: StockTilesRepository,
    private val qsTileConfigProvider: QSTileConfigProvider,
    @Background private val bgExecutor: Executor,
) : CoreStartable {

    override fun start() {
        bgExecutor.execute {
            val catalog =
                stockTilesRepository.stockTiles.joinToString(",") { tile ->
                    val spec = tile.spec
                    val label =
                        if (qsTileConfigProvider.hasConfig(spec)) {
                            qsTileConfigProvider.getConfig(spec).uiConfig.labelRes
                        } else {
                            Resources.ID_NULL
                        }
                    val name =
                        if (label == Resources.ID_NULL) ""
                        else context.resources.getResourceEntryName(label)
                    "$spec:$name"
                }
            val resolver = context.contentResolver
            if (catalog != Settings.Secure.getString(resolver, SecureLockscreen.TILE_CATALOG_KEY)) {
                Settings.Secure.putString(resolver, SecureLockscreen.TILE_CATALOG_KEY, catalog)
            }
        }
    }
}
