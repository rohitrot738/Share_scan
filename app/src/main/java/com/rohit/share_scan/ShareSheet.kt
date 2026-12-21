package com.rohit.share_scan

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A share's full sheet opened away from the home list, from a tap on its name in its Order Block chart
 * ([OrderBlockChartSheet]): the same [StockDetailSheet] its row in the home list opens, with the chart and trade plan,
 * the score, R/S, बड़े पैसे, संभावना, news and products. Everything besides the scan's row comes from the files the phone
 * already keeps, read off the main thread, so no request is made before the sheet's own. A share the scan holds
 * without a chart gets its short sheet instead ([UnchartedShareSheet]).
 */
object ShareSheet {
    /** Opens [stock]'s sheet once [activity] is started; [shown] gets the sheet, or null for the short one. */
    fun open(activity: AppCompatActivity, stock: ScanResult, shown: (BottomSheetDialog?) -> Unit = {}) {
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            val kept = withContext(Dispatchers.IO) { DetailFiles.read(app, stock.symbol) }
            activity.lifecycle.withStarted {
                val settings = AppSettings(activity)
                if (!stock.charted) {
                    UnchartedShareSheet(activity, kept.bigMoney, stock, settings.chartSite).show()
                    shown(null)
                } else {
                    shown(
                        StockDetailSheet(
                            activity,
                            stock,
                            settings.chartSite,
                            starred = stock.symbol in kept.watchlist,
                            alerts = settings.watchAlerts,
                            alert = ScanEngine.watchStates(activity)[stock.symbol],
                            cr360 = kept.cr360.of(stock.symbol),
                            bigMoney = kept.bigMoney,
                            sambhavna = kept.sambhavna,
                            setups = kept.setups,
                            products = kept.products,
                            photos = kept.photos,
                        ).show(),
                    )
                }
            }
        }
    }
}

/** What a share's sheet shows besides the scan's row, from the files kept on the phone. */
private class DetailFiles(
    val watchlist: Set<String>,
    val cr360: Cr360Book,
    val bigMoney: BigMoneyBook,
    val sambhavna: SambhavnaBook,
    val setups: SetupBook,
    val products: List<String>,
    val photos: ProductPhotos.Company?,
) {
    companion object {
        /** Off the main thread: the first read of each file holds every company. */
        fun read(context: Context, symbol: String): DetailFiles {
            val cr360 = Cr360Repository.book(context)
            return DetailFiles(
                watchlist = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
                    .getStringSet(Prefs.WATCHLIST, null).orEmpty().toSet(),
                cr360 = cr360,
                bigMoney = BigMoneyRepository.book(context),
                sambhavna = SambhavnaRepository.book(context),
                setups = SetupRepository.book(context),
                products = ProductRepository.book(context).of(symbol, cr360),
                photos = ProductRepository.photos(context).of(symbol),
            )
        }
    }
}
