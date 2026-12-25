package com.aroet.arousik.ui.components

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aroet.arousik.R
import com.google.android.gms.ads.*
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView

/**
 * Singleton Manager for Interstitial Ads
 * Compliant with Google AdMob Policies:
 * - Minimum 45s interval between ads
 * - Minimum 4 song clicks threshold
 * - Proper callback recycling & reload
 */
object InterstitialAdManager {
    private var interstitialAd: InterstitialAd? = null
    private var isAdLoading = false
    private var songClickCount = 0
    private var lastAdShowTime = 0L
    private const val CLICKS_BEFORE_AD = 4
    private const val MIN_INTERVAL_BETWEEN_ADS_MS = 45_000L

    fun loadAd(context: Context, adUnitId: String = "") {
        if (interstitialAd != null || isAdLoading) return
        isAdLoading = true

        val targetAdUnitId = if (adUnitId.isNotBlank()) adUnitId else context.getString(R.string.admob_interstitial_ad_unit_id)

        val adRequest = AdRequest.Builder().build()
        InterstitialAd.load(
            context,
            targetAdUnitId,
            adRequest,
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    isAdLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    isAdLoading = false
                }
            }
        )
    }

    fun onSongClicked(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        songClickCount++
        val currentTime = System.currentTimeMillis()
        if (songClickCount >= CLICKS_BEFORE_AD && (currentTime - lastAdShowTime >= MIN_INTERVAL_BETWEEN_ADS_MS)) {
            songClickCount = 0
            showAd(activity)
        }
    }

    fun showAd(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (interstitialAd != null) {
            interstitialAd?.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    interstitialAd = null
                    lastAdShowTime = System.currentTimeMillis()
                    loadAd(activity)
                }

                override fun onAdFailedToShowFullScreenContent(error: AdError) {
                    interstitialAd = null
                    loadAd(activity)
                }
            }
            interstitialAd?.show(activity)
        } else {
            loadAd(activity)
        }
    }
}

/**
 * Native Ad Component for embedding inside Song Lists
 * Automatically hides when no ad is available to avoid whitespace gaps.
 */
@Composable
fun NativeAdViewComposable(
    modifier: Modifier = Modifier,
    adUnitId: String = stringResource(R.string.admob_native_ad_unit_id)
) {
    var nativeAd by remember { mutableStateOf<NativeAd?>(null) }
    var isAdFailed by remember { mutableStateOf(false) }
    val context = LocalContext.current

    DisposableEffect(adUnitId) {
        val adLoader = AdLoader.Builder(context, adUnitId)
            .forNativeAd { ad ->
                nativeAd = ad
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    isAdFailed = true
                }
            })
            .build()
        adLoader.loadAd(AdRequest.Builder().build())

        onDispose {
            nativeAd?.destroy()
        }
    }

    if (nativeAd != null && !isAdFailed) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                factory = { ctx ->
                    val nativeAdView = NativeAdView(ctx)

                    val rootLayout = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }

                    // Icon / Image
                    val iconView = ImageView(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(dpToPx(ctx, 48), dpToPx(ctx, 48)).apply {
                            setMargins(0, 0, dpToPx(ctx, 12), 0)
                        }
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                    nativeAdView.iconView = iconView
                    rootLayout.addView(iconView)

                    // Middle Info Layout
                    val infoLayout = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }

                    val headerRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }

                    val badgeView = TextView(ctx).apply {
                        text = "Ad"
                        textSize = 10f
                        setTextColor(android.graphics.Color.WHITE)
                        setBackgroundColor(android.graphics.Color.parseColor("#FF9800"))
                        setPadding(dpToPx(ctx, 4), dpToPx(ctx, 1), dpToPx(ctx, 4), dpToPx(ctx, 1))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            setMargins(0, 0, dpToPx(ctx, 6), 0)
                        }
                    }
                    headerRow.addView(badgeView)

                    val headlineView = TextView(ctx).apply {
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(android.graphics.Color.WHITE)
                    }
                    nativeAdView.headlineView = headlineView
                    headerRow.addView(headlineView)

                    infoLayout.addView(headerRow)

                    val bodyView = TextView(ctx).apply {
                        textSize = 12f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(android.graphics.Color.LTGRAY)
                    }
                    nativeAdView.bodyView = bodyView
                    infoLayout.addView(bodyView)

                    rootLayout.addView(infoLayout)

                    // CTA Button
                    val ctaButton = Button(ctx).apply {
                        textSize = 11f
                        setPadding(dpToPx(ctx, 10), dpToPx(ctx, 2), dpToPx(ctx, 10), dpToPx(ctx, 2))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            setMargins(dpToPx(ctx, 8), 0, 0, 0)
                        }
                    }
                    nativeAdView.callToActionView = ctaButton
                    rootLayout.addView(ctaButton)

                    nativeAdView.addView(rootLayout)
                    nativeAdView
                },
                update = { view ->
                    try {
                        val ad = nativeAd ?: return@AndroidView
                        view.headlineView?.let { (it as? TextView)?.text = ad.headline }
                        view.bodyView?.let { (it as? TextView)?.text = ad.body ?: ad.advertiser ?: "Sponsored" }
                        view.iconView?.let {
                            if (ad.icon != null && ad.icon?.drawable != null) {
                                (it as? ImageView)?.setImageDrawable(ad.icon?.drawable)
                                it.visibility = View.VISIBLE
                            } else {
                                it.visibility = View.GONE
                            }
                        }
                        view.callToActionView?.let {
                            if (ad.callToAction != null) {
                                (it as? Button)?.text = ad.callToAction
                                it.visibility = View.VISIBLE
                            } else {
                                it.visibility = View.GONE
                            }
                        }
                        view.setNativeAd(ad)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            )
        }
    }
}

/**
 * Standard banner ad with a reserved loading slot that collapses when no ad fills.
 */
@Composable
fun BannerAdView(
    modifier: Modifier = Modifier,
    adUnitId: String = stringResource(R.string.admob_banner_ad_unit_id)
) {
    var isAdFailed by remember { mutableStateOf(false) }
    val adViewState = remember(adUnitId) { mutableStateOf<AdView?>(null) }

    DisposableEffect(adUnitId) {
        onDispose { adViewState.value?.destroy() }
    }

    if (!isAdFailed) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(50.dp),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { context ->
                    AdView(context).apply {
                        setAdSize(AdSize.BANNER)
                        this.adUnitId = adUnitId
                        adViewState.value = this
                        adListener = object : AdListener() {
                            override fun onAdFailedToLoad(error: LoadAdError) {
                                isAdFailed = true
                            }
                        }
                        loadAd(AdRequest.Builder().build())
                    }
                }
            )
        }
    }
}

/**
 * Displays a clearly labeled medium-rectangle ad inside the player artwork slot.
 * The album art remains visible while the ad loads, if it fails, and after the ad is closed.
 */
@Composable
fun ArtworkAdView(
    modifier: Modifier = Modifier,
    adUnitId: String = stringResource(R.string.admob_banner_ad_unit_id),
    fallbackContent: @Composable () -> Unit
) {
    var isAdLoaded by remember { mutableStateOf(false) }
    var isAdFailed by remember { mutableStateOf(false) }
    var isAdDismissed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val adView = remember(adUnitId, context) {
        AdView(context).apply {
            setAdSize(AdSize.MEDIUM_RECTANGLE)
            this.adUnitId = adUnitId
            visibility = View.INVISIBLE
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    isAdLoaded = true
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    isAdFailed = true
                }
            }
            loadAd(AdRequest.Builder().build())
        }
    }

    DisposableEffect(adView) {
        onDispose { adView.destroy() }
    }

    val showAd = isAdLoaded && !isAdFailed && !isAdDismissed
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (showAd) {
            Card(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) { }
        } else {
            fallbackContent()
        }

        AndroidView(
            modifier = Modifier
                .width(300.dp)
                .height(250.dp),
            factory = { adView },
            update = { view ->
                view.visibility = if (showAd) View.VISIBLE else View.INVISIBLE
            }
        )

        if (showAd) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .background(
                        color = Color(0xFFFF9800),
                        shape = RoundedCornerShape(4.dp)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "Ad",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable { isAdDismissed = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close ad and show album artwork",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun dpToPx(context: Context, dp: Int): Int {
    return (dp * context.resources.displayMetrics.density).toInt()
}
