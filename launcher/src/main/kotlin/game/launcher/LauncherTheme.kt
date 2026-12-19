package game.launcher

import java.awt.*
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.plaf.basic.BasicButtonUI
import javax.swing.plaf.basic.BasicProgressBarUI

internal object LauncherTheme {
    val ink = Color(0x101B20)
    val field = Color(0x1B2A30)
    val gold = Color(0xEDC487)
    val text = Color(0xF6F1E7)
    val muted = Color(0xB6C5C4)
    val line = Color(0x35474C)
    fun font(size: Int, bold: Boolean = false) = Font("Segoe UI", if (bold) Font.BOLD else Font.PLAIN, size)

    fun style(button: JButton, primary: Boolean = false) = with(button) {
        setUI(BasicButtonUI())
        font = font(15,true)
        isRolloverEnabled = true
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        border = BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(if (primary) gold else line),
            BorderFactory.createEmptyBorder(10,14,10,14))
        fun refresh() {
            background = when {
                !isEnabled -> line
                model.isPressed -> Color(0xBD995E)
                primary -> if (model.isRollover) Color(0xFFDA9F) else gold
                model.isRollover -> Color(0x31464D)
                else -> field
            }
            foreground = if (primary) ink else LauncherTheme.text
        }
        model.addChangeListener { refresh() }
        refresh()
    }

    fun label(value: String, size: Int, color: Color = muted) = JLabel(value).apply {
        font = font(size)
        foreground = color
    }

    fun progress(bar: JProgressBar) = with(bar) {
        setUI(BasicProgressBarUI())
        background = line
        foreground = gold
        border = null
        preferredSize = Dimension(1,5)
    }
}

internal class ValleyPanel : JPanel() {
    private val landscape = ImageIO.read(checkNotNull(javaClass.getResource("/valley.png")))

    override fun paintComponent(graphics: Graphics) {
        super.paintComponent(graphics)
        val g = graphics.create() as Graphics2D
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            val scale = maxOf(width.toDouble()/landscape.width,height.toDouble()/landscape.height)
            val w = (landscape.width*scale).toInt()
            g.drawImage(landscape, ((width-w)*0.5).toInt(),0,w,(landscape.height*scale).toInt(),null)
            g.paint = GradientPaint(0f,height*0.28f,Color(4,18,23,0),0f,height.toFloat(),Color(5,16,21,246))
            g.fillRect(0,0,width,height)
            val y = height-157
            g.color = LauncherTheme.gold
            g.stroke = BasicStroke(2f)
            g.drawPolyline(intArrayOf(40,57,67,81,105),intArrayOf(y,y-21,y-10,y-34,y),5)
            g.drawLine(40,y,106,y)
            g.drawLine(119,y,width-40,y)
            g.font = LauncherTheme.font(13,true)
            g.drawString("К О О П Е Р А Т И В Н А Я    R P G",40,y+34)
            g.color = LauncherTheme.text
            g.font = Font("Serif",Font.BOLD,minOf(52,width/10))
            g.drawString("Туманные земли",37,y+95)
        } finally { g.dispose() }
    }
}
