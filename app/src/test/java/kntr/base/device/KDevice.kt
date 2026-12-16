package kntr.base.device

/** The KMP device facade, as far as the ad stack's Android ID goes. */
object KDevice {
    @JvmField var id: String? = null

    fun getAndroidId(): String? = id
}
