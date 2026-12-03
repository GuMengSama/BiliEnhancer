package kntr.app.ad.biz.videodetail.pausedpage;

import com.bapis.bilibili.app.viewunite.v1.KTabType;
import java.util.List;
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageData;
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult;
import kotlin.coroutines.jvm.internal.ContinuationImpl;
import kotlin.jvm.functions.Function2;

/** The R8-named pause-ad API: a received-result class beside the request-result class, as in the host. */
public final class b {
    public static final b a = new b();

    public int requests;

    public static final class a {
        public final b.C0001b a;

        public a(b.C0001b result) {
            this.a = result;
        }
    }

    public static final class C0001b implements IAdPausedPageRequestResult {
        public final IAdPausedPageData a;
        public final ResultType b;
        public final String c;
        public final String d;
        public final String e;
        public final String f;

        public C0001b(IAdPausedPageData data, ResultType type, String failedType, String stage, String failedReason, String errorCode) {
            this.a = data;
            this.b = type;
            this.c = failedType;
            this.d = stage;
            this.e = failedReason;
            this.f = errorCode;
        }

        @Override
        public IAdPausedPageData getData() {
            return a;
        }

        @Override
        public String getErrorCode() {
            return f;
        }

        @Override
        public String getFailedReason() {
            return e;
        }

        @Override
        public String getFailedType() {
            return c;
        }

        @Override
        public ResultType getResultType() {
            return b;
        }

        @Override
        public String getStage() {
            return d;
        }
    }

    public Object c(
        long j, long j2, KTabType tab, String str, int i, long j3, long j4, int i2, int i3, boolean theseus, List<Object> ctxAds,
        int i4, String str2, String str3, Function2<Object, Object, Object> report, ContinuationImpl continuation
    ) {
        requests++;
        return new a(new C0001b(new IAdPausedPageData() {
        }, IAdPausedPageRequestResult.ResultType.AD, null, "served", null, null)).a;
    }
}
