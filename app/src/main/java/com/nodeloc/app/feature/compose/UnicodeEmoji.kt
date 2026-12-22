package com.nodeloc.app.feature.compose

import androidx.annotation.StringRes
import com.nodeloc.app.R

/**
 * The standard emoji, for the panel that stands in the keyboard's place.
 *
 * The server's catalogue is the site's own packs only — it leaves the
 * standard ones to the keyboard — but with the panel up there is no keyboard
 * to get them from, and a trip back to it for a thumbs-up is the trip the
 * panel exists to save. They go into the text as the characters they are,
 * not as shortcodes: the handset draws them and every reader's does too.
 *
 * Only characters that are emoji on their own: the ones that need a
 * variation selector to stop being a text glyph are left out, bar the few
 * nobody would forgive the absence of, which carry theirs.
 */
class UnicodeEmojiGroup(val key: String, @StringRes val label: Int, val emojis: List<String>)

private fun set(all: String): List<String> = all.split(' ').filter { it.isNotEmpty() }

val UNICODE_EMOJI: List<UnicodeEmojiGroup> = listOf(
    UnicodeEmojiGroup(
        "u-people",
        R.string.emoji_group_people,
        set(
            "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😙 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 " +
                "🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 " +
                "🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 " +
                "💀 💩 🤡 👻 👽 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊 👋 🤚 ✋ 🖖 👌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 " +
                "👉 👆 👇 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 💪 👀 👂 👃 👄 💋 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 " +
                "💔 💕 💞 💓 💗 💖 💘 💝 💯 💢 💥 💫 💦 💨 💤",
        ),
    ),
    UnicodeEmojiGroup(
        "u-nature",
        R.string.emoji_group_nature,
        set(
            "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 " +
                "🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦏 🐪 🦒 🐃 🐂 🐄 🐎 " +
                "🐖 🐏 🐑 🐐 🦌 🐕 🐩 🐈 🐓 🦃 🐇 🐁 🦔 🐾 🐉 🌵 🎄 🌲 🌳 🌴 🌱 🌿 🍀 🎍 🍃 🍂 🍁 🍄 🌾 💐 " +
                "🌷 🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌚 🌙 ⭐ 🌟 ✨ ⚡ 🔥 🌈 ☀️ ☁️ ❄️ ⛄ 💧 🌊",
        ),
    ),
    UnicodeEmojiGroup(
        "u-food",
        R.string.emoji_group_food,
        set(
            "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥒 🌽 🥕 🥔 🍠 🥐 🍞 🥖 🧀 🥚 " +
                "🍳 🥞 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🍢 🍡 🍧 🍨 " +
                "🍦 🥧 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🥛 🍼 ☕ 🍵 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🍾 🥤",
        ),
    ),
    UnicodeEmojiGroup(
        "u-activity",
        R.string.emoji_group_activity,
        set(
            "⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥅 🏒 🏏 ⛳ 🏹 🎣 🥊 🥋 🎽 🛹 🎿 🏆 🥇 🥈 🥉 🏅 🎫 🎪 🎭 🎨 " +
                "🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🎻 🎲 🎯 🎳 🎮 🎰 🧩 🎉 🎊 🎈 🎁 🎀",
        ),
    ),
    UnicodeEmojiGroup(
        "u-travel",
        R.string.emoji_group_travel,
        set(
            "🚗 🚕 🚙 🚌 🚎 🚓 🚑 🚒 🚐 🚚 🚛 🚜 🛵 🚲 🛴 🚨 🚔 🚍 🚘 🚖 🚡 🚠 🚟 🚃 🚋 🚞 🚝 🚄 🚅 🚈 " +
                "🚂 🚆 🚇 🚊 🚉 ✈️ 🛫 🛬 🚀 🛸 🚁 🛶 ⛵ 🚤 🚢 ⚓ ⛽ 🚧 🚦 🚥 🗿 🗽 🗼 🏰 🏯 🎡 🎢 🎠 ⛲ 🌋 " +
                "🗻 ⛺ 🏠 🏡 🏢 🏬 🏥 🏦 🏨 🏪 🏫 ⛪ 🕌 🗾 🎑 🌅 🌄 🌠 🎇 🎆 🌇 🌆 🌃 🌌 🌉 🌁",
        ),
    ),
    UnicodeEmojiGroup(
        "u-objects",
        R.string.emoji_group_objects,
        set(
            "⌚ 📱 💻 💽 💾 💿 📀 📷 📸 📹 🎥 📞 📟 📠 📺 📻 ⏰ ⌛ ⏳ 📡 🔋 🔌 💡 🔦 💸 💵 💴 💶 💷 💰 " +
                "💳 💎 🔧 🔨 🔩 🔫 💣 🔪 🚬 🔮 💈 🔭 🔬 💊 💉 🚽 🚿 🛁 🔑 🚪 🧸 🛒 📩 📨 📧 💌 📦 📜 📃 📄 " +
                "📊 📈 📉 📅 📆 📇 📋 📁 📂 📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🔗 📎 📐 📏 📌 📍 📝 🔍 🔎 🔒 🔓",
        ),
    ),
    UnicodeEmojiGroup(
        "u-symbols",
        R.string.emoji_group_symbols,
        set(
            "✅ ❌ ❎ ⭕ ❗ ❓ ❕ ❔ 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🔺 🔻 🔸 🔹 🔶 🔷 🔳 🔲 ⬛ ⬜ ➕ ➖ ➗ " +
                "💲 🔙 🔚 🔛 🔜 🔝 🆗 🆕 🆒 🆓 🆙 🆘 🆚 🈶 🈚 🈸 🈺 🉐 🈹 🈲 🉑 🈴 🈳 🚫 ⛔ 📛 🔞 🚸 🔱 🔰 " +
                "⏩ ⏪ ⏫ ⏬ 🔼 🔽 🔄 🔃 🎵 🎶 🔔 🔕 📣 📢 💬 💭 🃏 🎴 🀄",
        ),
    ),
)
