package com.bilibili.ad.adview.videodetail.pausedpage;

import com.bapis.bilibili.app.viewunite.v1.KTabType;
import java.util.List;
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageData;
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;

public final class VDPausedPage {
    /** A pause ad the server sent. */
    public static final class Served implements IAdPausedPageRequestResult {
        @Override
        public IAdPausedPageData getData() {
            return new IAdPausedPageData() {
            };
        }

        @Override
        public String getErrorCode() {
            return null;
        }

        @Override
        public String getFailedReason() {
            return null;
        }

        @Override
        public String getFailedType() {
            return null;
        }

        @Override
        public ResultType getResultType() {
            return ResultType.AD;
        }

        @Override
        public String getStage() {
            return "served";
        }
    }

    public int requests;

    /** The real one suspends on a network request. This one answers at once, which is all a caller can tell. */
    public Object requestPausedPage(
        long j, long j2, KTabType tab, String str, int i, long j3, long j4, int i2, int i3, List<Object> ctxAds,
        int i4, String str2, String str3, Function2<Object, Object, Object> report, Continuation<Object> continuation
    ) {
        requests++;
        return new Served();
    }
}
