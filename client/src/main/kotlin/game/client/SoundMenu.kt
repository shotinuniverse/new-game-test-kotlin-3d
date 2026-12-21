package game.client

internal class SoundMenu {
    var open = false
    private var error: String? = null
    fun layout(w: Float,h: Float,mx: Float,my: Float,click: Boolean) {
        val scale = minOf(w/700f,h/470f,1.4f)
        val x = (w-620f*scale)/2
        val y = (h-360f*scale)/2
        val px = (mx-x)/scale
        val py = (my-y)/scale
        if (!click) {
            Ui.rect(0f,0f,w,h,0.02f,0.015f,0.015f,0.75f)
            Ui.rect(x,y,620f*scale,360f*scale,0.10f,0.07f,0.04f,1f)
            Ui.text("Звук",x+24*scale,y+20*scale,30*scale,1f,0.85f,0.6f)
        }
        SoundChannel.entries.forEachIndexed { i,channel ->
            val top = 85f+i*65
            if (click && px in 250f..580f && py in top-8..top+30) {
                error = runCatching { AudioSettings.current.set(channel,(px-250)/330) }
                    .exceptionOrNull()?.let { "Не удалось сохранить громкость" }
            }
            if (!click) {
                val gain = AudioSettings.current.value(channel)
                Ui.text(channel.title,x+24*scale,y+top*scale,19*scale,1f,0.9f,0.75f)
                Ui.rect(x+250*scale,y+(top+8)*scale,330*scale,7*scale,0.3f,0.23f,0.15f,1f)
                Ui.rect(x+250*scale,y+(top+8)*scale,330*gain*scale,7*scale,0.85f,0.61f,0.29f,1f)
                Ui.text("${(gain*100).toInt()}%",x+520*scale,y+(top-15)*scale,14*scale,1f,0.9f,0.7f)
            }
        }
        if (click && px in 24f..180f && py in 295f..345f) open = false
        if (!click) {
            Ui.text("Назад",x+24*scale,y+308*scale,20*scale,1f,0.85f,0.6f)
            error?.let { Ui.text(it,x+180*scale,y+310*scale,15*scale,1f,0.7f,0.6f) }
        }
    }
}
