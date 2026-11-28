package com.andserver

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Design System Liquid Glass & Glassmorphism do AndServer.
 * Superfícies translúcidas com refração especular, gradientes cromáticos sutis,
 * cantos arredondados orgânicos e indicadores luminosos de pulso.
 */
object UiTheme {
    // Fundo profundo e camadas de vidro (Liquid Glass)
    val bg = Color.rgb(8, 11, 18)                 // #080B12 Fundo cósmico ultra-escuro
    val bgGradientTop = Color.rgb(13, 19, 33)     // #0D1321 Gradiente superior ambiente
    val bgGradientBottom = Color.rgb(6, 9, 15)    // #06090F Gradiente inferior

    // Superfícies translúcidas de vidro
    val glassCardBg = Color.argb(185, 16, 24, 39)    // Frosted dark glass
    val glassCardBorder = Color.argb(45, 255, 255, 255) // Borda especular de refração
    val glassInnerBg = Color.argb(130, 24, 34, 54)   // Superfície interna translúcida
    val glassInnerBorder = Color.argb(32, 255, 255, 255)
    val glassGlowWhite = Color.argb(70, 255, 255, 255)

    // Paleta funcional mantida para compatibilidade
    val panel = Color.rgb(16, 23, 38)
    val panelAlt = Color.rgb(24, 34, 54)
    val panelBorder = Color.rgb(38, 52, 80)

    // Acentos luminosos
    val mint = Color.rgb(16, 185, 129)       // #10B981 Emerald vibrante (Online)
    val mintDark = Color.argb(40, 16, 185, 129) // Fundo vítreo emerald
    val skyBlue = Color.rgb(56, 189, 248)    // #38BDF8 Sky Blue (WAN/Public)
    val skyBlueDark = Color.argb(40, 56, 189, 248)
    val violet = Color.rgb(168, 85, 247)     // #A855F7 Violeta Neon (Telemetria/RAM)
    val violetDark = Color.argb(40, 168, 85, 247)
    val rose = Color.rgb(244, 63, 94)        // #F43F5E Vermelho Rosé (Parar/Erro)
    val roseDark = Color.argb(45, 244, 63, 94)
    val amber = Color.rgb(245, 158, 11)      // #F59E0B Âmbar (Alerta/Standby)
    val amberDark = Color.argb(40, 245, 158, 11)

    // Tipografia nítida
    val textPrimary = Color.rgb(248, 250, 252) // #F8FAFC
    val textMuted = Color.rgb(148, 163, 184)   // #94A3B8
    val textSubtle = Color.rgb(100, 116, 139)  // #64748B

    fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    fun roundedDrawable(
        context: Context,
        bgColor: Int,
        strokeColor: Int = 0,
        strokeWidth: Int = 0,
        radius: Float = dp(context, 16).toFloat()
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(bgColor)
        if (strokeWidth > 0 && strokeColor != 0) {
            setStroke(strokeWidth, strokeColor)
        }
    }

    /**
     * Cria um cartão moderno com estética Liquid Glass (superfície fosca translúcida com borda de refração).
     */
    fun glassCard(context: Context, radiusDp: Int = 18): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedDrawable(
            context,
            glassCardBg,
            glassCardBorder,
            dp(context, 1),
            dp(context, radiusDp).toFloat()
        )
        val p = dp(context, 18)
        setPadding(p, p, p, p)
    }

    /**
     * Superfície interna de vidro para caixas de endereço, botões e controles aninhados.
     */
    fun glassInner(context: Context, radiusDp: Int = 14): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedDrawable(
            context,
            glassInnerBg,
            glassInnerBorder,
            dp(context, 1),
            dp(context, radiusDp).toFloat()
        )
        val p = dp(context, 14)
        setPadding(p, p, p, p)
    }

    /**
     * Mantém compatibilidade com UiTheme.card(context) anterior migrando para o visual Liquid Glass.
     */
    fun card(context: Context): LinearLayout = glassCard(context, 18)

    fun label(
        context: Context,
        text: String,
        size: Int,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    fun marginTop(context: Context, v: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, v)
        }

    fun sectionTitle(context: Context, title: String, subtitle: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(context, title, 18, textPrimary, bold = true))
            addView(label(context, subtitle, 13, textMuted).apply {
                setPadding(0, dp(context, 4), 0, dp(context, 12))
            })
        }

    /**
     * Cria uma pílula (Pill Badge) líquida moderna com ponto de luz indicador e fundo translúcido.
     */
    fun liquidBadge(
        context: Context,
        text: String,
        glowColor: Int,
        bgColor: Int
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedDrawable(context, bgColor, Color.argb(45, 255, 255, 255), dp(context, 1), dp(context, 20).toFloat())
        setPadding(dp(context, 10), dp(context, 5), dp(context, 12), dp(context, 5))

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(glowColor)
            }
        }
        val dotParams = LinearLayout.LayoutParams(dp(context, 7), dp(context, 7)).apply {
            rightMargin = dp(context, 6)
        }
        addView(dot, dotParams)

        val txt = TextView(context).apply {
            this.text = text
            textSize = 11f
            setTextColor(glowColor)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        addView(txt)
    }

    /**
     * Barra de progresso orgânica Liquid Glass (para telemetria de RAM e armazenamento).
     */
    fun liquidProgressBar(
        context: Context,
        progressPercent: Int,
        activeColor: Int
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = roundedDrawable(context, Color.argb(90, 15, 22, 35), glassInnerBorder, dp(context, 1), dp(context, 6).toFloat())
        val totalH = dp(context, 8)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, totalH)

        val fillPercent = progressPercent.coerceIn(0, 100)
        val fillView = View(context).apply {
            background = roundedDrawable(context, activeColor, 0, 0, dp(context, 6).toFloat())
        }
        val fillParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, fillPercent.toFloat())
        val emptyParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (100 - fillPercent).toFloat())

        addView(fillView, fillParams)
        if (fillPercent < 100) {
            addView(View(context), emptyParams)
        }
    }

    /**
     * Botão moderno Liquid Glass com suporte a gradiente vítreo e efeitos de toque.
     */
    fun glassButton(
        context: Context,
        title: String,
        isPrimary: Boolean = false,
        primaryColor: Int = mint,
        action: () -> Unit
    ): Button = Button(context).apply {
        text = title
        textSize = 13f
        isAllCaps = false
        setTextColor(if (isPrimary) Color.WHITE else textPrimary)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)

        val defaultBg = if (isPrimary) {
            GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(primaryColor, if (primaryColor == mint) skyBlue else Color.rgb(225, 29, 72))
            ).apply {
                cornerRadius = dp(context, 14).toFloat()
            }
        } else {
            roundedDrawable(context, glassInnerBg, glassInnerBorder, dp(context, 1), dp(context, 14).toFloat())
        }

        background = defaultBg
        setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
        setOnClickListener { action() }
    }

    fun actionButton(
        context: Context,
        title: String,
        action: () -> Unit
    ): Button = glassButton(context, title, isPrimary = false, action = action)
}
