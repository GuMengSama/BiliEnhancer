package kntr.common.compose.launcher

import android.app.Activity
import android.os.Parcel
import android.os.Parcelable

/** Stands in for Bilibili's page that shows any KMP screen. */
class VertexActivity : Activity()

/** Stands in for the link Bilibili hands that page, with the fields 9.25.0 has. */
class RouteVertexSource(@JvmField val a: String) : Parcelable {
    override fun describeContents() = 0
    override fun writeToParcel(parcel: Parcel, flags: Int) = parcel.writeString(a)

    companion object {
        @JvmField val CREATOR = object : Parcelable.Creator<RouteVertexSource> {
            override fun createFromParcel(parcel: Parcel) = RouteVertexSource(parcel.readString()!!)
            override fun newArray(size: Int) = arrayOfNulls<RouteVertexSource>(size)
        }
    }
}
