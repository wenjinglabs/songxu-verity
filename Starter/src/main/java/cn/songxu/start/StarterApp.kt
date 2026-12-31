package cn.songxu.start

class StarterApp : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        cn.songxu.download.Support.install(this,EngineInfo.VERSION)
    }
}
