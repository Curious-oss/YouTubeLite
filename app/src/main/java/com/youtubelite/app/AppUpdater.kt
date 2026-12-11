package com.youtubelite.app

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class RemoteUpdateConfig(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val forceUpdate: Boolean,
    val title: String,
    val message: String,
    val whatsNew: List<String>,
    val downloadUrl: String
)

object AppUpdater {

    // Replace with your Firebase Realtime Database JSON URL, e.g.:
    // "https://YOUR-PROJECT-ID-default-rtdb.firebaseio.com/update.json"
    private const val FIREBASE_UPDATE_JSON_URL =
        "https://lite-aryan-297.web.app/update.json"

    private const val INSTAGRAM_URL = "https://www.instagram.com/aryan_ranjan_297/"
    private const val INSTAGRAM_HANDLE = "@aryan_ranjan_297"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun checkForUpdate(activity: Activity, currentVersionCode: Int) {
        executor.execute {
            val config = fetchConfig() ?: return@execute
            val hasNewVersion = config.latestVersionCode > currentVersionCode
            val mustBlockApp = config.forceUpdate

            if (!mustBlockApp && !hasNewVersion) return@execute

            mainHandler.post {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    showUpdateDialog(activity, config, mustBlockApp)
                }
            }
        }
    }

    private fun fetchConfig(): RemoteUpdateConfig? {
        return runCatching {
            val conn = (URL(FIREBASE_UPDATE_JSON_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                useCaches = false
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (body.isBlank() || body.trim() == "null") return null
            val json = JSONObject(body)
            val whatsNewList = mutableListOf<String>()
            val arr = json.optJSONArray("whatsNew")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) whatsNewList.add(item)
                }
            }
            RemoteUpdateConfig(
                latestVersionCode = json.optInt("latestVersionCode", 1),
                latestVersionName = json.optString("latestVersionName", ""),
                forceUpdate = json.optBoolean("forceUpdate", false),
                title = json.optString("title", "Update Required"),
                message = json.optString(
                    "message",
                    "A new version of YouTube Lite is available. Please update to continue."
                ),
                whatsNew = whatsNewList,
                downloadUrl = json.optString("downloadUrl", "")
            )
        }.getOrNull()
    }

    fun showCreditDialog(activity: Activity) {
        val d = activity.resources.displayMetrics.density
        val card = createAnimatedCardContainer(activity, d)

        // App Logo
        val logo = ImageView(activity).apply {
            setImageResource(R.drawable.ic_launcher)
        }
        val logoLp = LinearLayout.LayoutParams((62 * d).toInt(), (62 * d).toInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, (4 * d).toInt(), 0, (12 * d).toInt())
        }
        card.addView(logo, logoLp)

        // Title
        card.addView(TextView(activity).apply {
            text = "YouTube Lite"
            setTextColor(Color.WHITE)
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        })

        // Made by badge
        val badgeBg = GradientDrawable().apply {
            setColor(Color.parseColor("#242424"))
            cornerRadius = 16f * d
            setStroke((1 * d).toInt(), Color.parseColor("#383838"))
        }
        val madeBy = TextView(activity).apply {
            text = "Made by - Aryan"
            setTextColor(Color.parseColor("#E8E8E8"))
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            background = badgeBg
            gravity = Gravity.CENTER
            setPadding((16 * d).toInt(), (6 * d).toInt(), (16 * d).toInt(), (6 * d).toInt())
        }
        val badgeLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, (10 * d).toInt(), 0, (18 * d).toInt())
        }
        card.addView(madeBy, badgeLp)

        // Instagram Button with official Instagram gradient & logo
        val instaBtn = createInstagramButton(activity, d)
        val instaLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(0, 0, 0, (10 * d).toInt())
        }
        card.addView(instaBtn, instaLp)

        val dialog = buildCenteredDialog(activity, card, cancelable = true)

        // Continue Button
        val continueBg = GradientDrawable().apply {
            setColor(Color.parseColor("#2A2A2A"))
            cornerRadius = 22f * d
        }
        val continueBtn = TextView(activity).apply {
            text = "Continue"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = continueBg
            setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
            setOnClickListener { dialog.dismiss() }
        }
        card.addView(continueBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.show()
        animateDialogEntrance(card)
    }

    private fun showUpdateDialog(activity: Activity, config: RemoteUpdateConfig, locked: Boolean) {
        val d = activity.resources.displayMetrics.density
        val card = createAnimatedCardContainer(activity, d)

        val logo = ImageView(activity).apply {
            setImageResource(R.drawable.ic_launcher)
        }
        val logoLp = LinearLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, (2 * d).toInt(), 0, (12 * d).toInt())
        }
        card.addView(logo, logoLp)

        card.addView(TextView(activity).apply {
            text = config.title.ifBlank { "Update Required" }
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        })

        if (config.latestVersionName.isNotBlank()) {
            card.addView(TextView(activity).apply {
                text = "Version ${config.latestVersionName}"
                setTextColor(Color.parseColor("#FF4D6A"))
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, (4 * d).toInt(), 0, 0)
            })
        }

        card.addView(TextView(activity).apply {
            text = config.message
            setTextColor(Color.parseColor("#BBBBBB"))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, (10 * d).toInt(), 0, (14 * d).toInt())
        })

        if (config.whatsNew.isNotEmpty()) {
            val boxBg = GradientDrawable().apply {
                setColor(Color.parseColor("#222222"))
                cornerRadius = 14f * d
                setStroke((1 * d).toInt(), Color.parseColor("#333333"))
            }
            val whatsNewBox = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = boxBg
                setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            }
            whatsNewBox.addView(TextView(activity).apply {
                text = "What's New"
                setTextColor(Color.WHITE)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, (6 * d).toInt())
            })
            config.whatsNew.forEach { feat ->
                whatsNewBox.addView(TextView(activity).apply {
                    text = "•  $feat"
                    setTextColor(Color.parseColor("#D5D5D5"))
                    textSize = 12.5f
                    setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
                })
            }
            val boxLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 0, (16 * d).toInt())
            }
            card.addView(whatsNewBox, boxLp)
        }

        val dialog = buildCenteredDialog(activity, card, cancelable = !locked)

        if (config.downloadUrl.isNotBlank()) {
            val dlBg = GradientDrawable().apply {
                setColor(Color.parseColor("#FF0033"))
                cornerRadius = 22f * d
            }
            val dlBtn = TextView(activity).apply {
                text = "Download Update"
                setTextColor(Color.WHITE)
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = dlBg
                setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
                setOnClickListener {
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(config.downloadUrl)))
                    }
                }
            }
            val dlLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 0, (10 * d).toInt())
            }
            card.addView(dlBtn, dlLp)
        }

        card.addView(
            createInstagramButton(activity, d),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 0, if (!locked) (10 * d).toInt() else (4 * d).toInt())
            }
        )

        if (!locked) {
            val laterBg = GradientDrawable().apply {
                setColor(Color.parseColor("#2A2A2A"))
                cornerRadius = 22f * d
            }
            card.addView(TextView(activity).apply {
                text = "Later"
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = laterBg
                setPadding(0, (11 * d).toInt(), 0, (11 * d).toInt())
                setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        card.addView(TextView(activity).apply {
            text = "Made by - Aryan"
            setTextColor(Color.parseColor("#777777"))
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, (12 * d).toInt(), 0, 0)
        })

        dialog.show()
        animateDialogEntrance(card)
    }

    private fun createAnimatedCardContainer(activity: Activity, d: Float): LinearLayout {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#181818"))
            cornerRadius = 24f * d
            setStroke((1.2f * d).toInt(), Color.parseColor("#2E2E2E"))
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding((22 * d).toInt(), (24 * d).toInt(), (22 * d).toInt(), (22 * d).toInt())
        }
    }

    private fun createInstagramButton(activity: Activity, d: Float): LinearLayout {
        val instaBg = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.parseColor("#F58529"),
                Color.parseColor("#DD2A7B"),
                Color.parseColor("#8134AF")
            )
        ).apply {
            cornerRadius = 22f * d
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = instaBg
            setPadding((16 * d).toInt(), (11 * d).toInt(), (16 * d).toInt(), (11 * d).toInt())
            setOnClickListener {
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(INSTAGRAM_URL)))
                }
            }
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_instagram)
            }, LinearLayout.LayoutParams((20 * d).toInt(), (20 * d).toInt()))
            addView(TextView(activity).apply {
                text = "  $INSTAGRAM_HANDLE"
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
        }
    }

    private fun buildCenteredDialog(activity: Activity, card: View, cancelable: Boolean): Dialog {
        val d = activity.resources.displayMetrics.density
        val wrapper = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
            addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(wrapper)
            setCancelable(cancelable)
            setCanceledOnTouchOutside(cancelable)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setDimAmount(0.7f)
            }
        }
    }

    private fun animateDialogEntrance(view: View) {
        view.alpha = 0f
        view.scaleX = 0.82f
        view.scaleY = 0.82f
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(320)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
    }
}
