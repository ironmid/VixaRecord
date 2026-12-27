package io.github.midvella.vixarecord.ui

import android.app.NotificationManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.TextUtils
import android.text.format.Formatter
import android.view.*
import android.widget.*
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.capture.duration
import io.github.midvella.vixarecord.storage.*
import java.text.DateFormat
import java.util.Date

fun Studio.confirm(uris: List<Uri>) {
    sheet(getString(R.string.delete),getString(R.string.delete_ask, uris.size)) { dialog ->
        add(button(getString(R.string.delete)) {
            dialog.dismiss()
            io.execute {
                val store = Clips(this@confirm)
                val count = uris.count {
                    val deleted = store.delete(it)
                    if (deleted) getSystemService(NotificationManager::class.java).cancel(it.hashCode())
                    deleted
                }
                runOnUiThread {
                    if (!isDestroyed) {
                        if (count != uris.size) message(R.string.delete_error)
                        chosen.clear()
                        load()
                    }
                }
            }
        })
        space(dp(8))
        add(button(getString(R.string.cancel)) { dialog.dismiss() })
    }
}

private fun Studio.orderName(sort: Order) = getString(when (sort) {
    Order.NEWEST -> R.string.newest
    Order.LARGEST -> R.string.largest
    Order.LONGEST -> R.string.longest
})

fun Studio.library() = stack().apply {
    setPadding(dp(20),dp(6),dp(20),0)
    val items = clips.orEmpty()
    val selecting = chosen.isNotEmpty()
    add(header(getString(R.string.library), if (items.isEmpty()) null else
        button(getString(if (selecting) R.string.cancel else R.string.select_all)) {
            if (selecting) chosen.clear() else chosen.addAll(items.map { it.uri })
            refresh()
        }))
    if (items.isEmpty()) {
        add(stack(center = true).apply {
            add(icon(Glyph.CLIPS,colors.accent),dp(52),dp(52))
            space(dp(16))
            val string = when {
                loadFailed -> R.string.load_error
                clips == null -> R.string.loading
                else -> R.string.empty
            }
            add(label(getString(string),20,weight = 700, align = Gravity.CENTER).apply {
                if (loadFailed) tap { load() }
            })
            if (string == R.string.empty) {
                space(dp(9))
                add(label(getString(R.string.empty_hint),15,colors.muted,align = Gravity.CENTER))
                space(dp(24))
                add(button(getString(R.string.start)) { navigate(0) },WRAP)
            }
        },FULL,0,1f)
    } else {
        val total = Formatter.formatShortFileSize(this@library, items.sumOf { it.bytes })
        val count = if (items.size == 1) getString(R.string.single) else getString(R.string.clips,items.size)
        add(stack(true).apply {
            if (selecting) {
                add(label(getString(R.string.selected,chosen.size),14,colors.muted),0,WRAP,1f)
                add(button(getString(R.string.share)) { open(Clips.share(chosen.toList())) },WRAP)
                space(dp(6))
                add(button(getString(R.string.delete)) { confirm(chosen.toList()) },WRAP)
            } else {
                add(label("$count  ·  $total",14,colors.muted),0,WRAP,1f)
                add(button(orderName(preferences.sort)) {
                    choose(R.string.sort,Order.entries,preferences.sort,::orderName) {
                        preferences.sort = it
                        firstClip = 0
                        load()
                    }
                },WRAP)
            }
        })
        space(dp(16))
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT,resources.configuration.locales[0])
        val list = ListView(this@library)
        list.divider = ColorDrawable(colors.canvas)
        list.dividerHeight = dp(10)
        list.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, old: View?, parent: ViewGroup): View {
                val clip = items[position]
                val active = clip.uri in chosen
                fun toggle() {
                    firstClip = list.firstVisiblePosition
                    if (!chosen.add(clip.uri)) chosen.remove(clip.uri)
                    refresh()
                }
                val size = Formatter.formatShortFileSize(this@library,clip.bytes)
                return stack(true).apply {
                    background = box(if (active) colors.tint else colors.card, 20)
                    setPadding(dp(12),dp(15),dp(8),dp(15))
                    add(stack(true,true).apply {
                        background = box(colors.tint,16)
                        add(icon(if (active) Glyph.CHECK else Glyph.SELECT,colors.accent),dp(20),dp(20))
                    }.tap(getString(R.string.select)) { toggle() },dp(45),dp(45))
                    space(dp(10))
                    add(stack().apply {
                        add(label(clip.title.removeSuffix(".mp4"),14,weight = 650).apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        space(dp(5))
                        add(label("${duration(clip.seconds)}  ·  $size",13,colors.muted))
                        add(label(date.format(Date(clip.created)),12,colors.muted))
                    },0,WRAP,1f)
                    if (!selecting) add(stack(true,true).apply {
                        add(icon(Glyph.SHARE,colors.accent),dp(20),dp(20))
                    }.tap(getString(R.string.share)) { open(Clips.share(listOf(clip.uri))) },dp(44),dp(48))
                    setOnLongClickListener { toggle(); true }
                }.tap { if (selecting) toggle() else open(Clips.play(clip.uri)) }
            }
        }
        list.setSelection(firstClip.coerceAtMost(items.lastIndex))
        add(list,FULL,0,1f)
    }
}
