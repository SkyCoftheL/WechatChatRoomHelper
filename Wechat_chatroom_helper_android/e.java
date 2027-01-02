package zt5;

import ab1.r2;
import android.content.Context;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import ci5.hu7;
import com.tencent.mars.xlog.Log;
import com.tencent.mm.R;
import com.tencent.mm.plugin.messenger.foundation.h2;
import com.tencent.mm.sdk.platformtools.d9;
import com.tencent.mm.sdk.platformtools.p4;
import com.tencent.mm.storage.a4;
import com.tencent.mm.storage.m4;
import com.tencent.mm.storage.ra;
import com.tencent.mm.storage.sa;
import com.tencent.thumbplayer.core.common.TPMediaCodecProfileLevel;
import com.tencent.wcdb.core.Database;
import gt3.c4;
import h30.h5;
import j91.b1;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import jr0.i1;
import o61.a2;
import o61.e2;
import o61.i9;
import r30.k1;
import tm.f2;
import tm.j2;
import vg5.m1;
import xw.l3;

/* JADX INFO: loaded from: classes10.dex */
public abstract class e extends dy3.a {

    /* JADX INFO: renamed from: d, reason: collision with root package name */
    public final Context f567547d;

    /* JADX INFO: renamed from: e, reason: collision with root package name */
    public final eg6.g f567548e;

    /* JADX INFO: renamed from: f, reason: collision with root package name */
    public final eg6.g f567549f;

    /* JADX INFO: renamed from: g, reason: collision with root package name */
    public final ConcurrentHashMap f567550g;

    /* JADX INFO: renamed from: h, reason: collision with root package name */
    public final ArrayList f567551h;

    /* JADX INFO: renamed from: i, reason: collision with root package name */
    public boolean f567552i;

    /* JADX INFO: renamed from: m, reason: collision with root package name */
    public final eg6.g f567553m;

    /* JADX INFO: renamed from: n, reason: collision with root package name */
    public final eg6.g f567554n;

    public e(Context context) {
        kotlin.jvm.internal.p.i(context, "context");
        this.f567547d = context;
        this.f567548e = eg6.h.b(b.f567539d);
        this.f567549f = eg6.h.b(a.f567498d);
        this.f567550g = new ConcurrentHashMap();
        this.f567551h = new ArrayList();
        int iO = p4.R("message_fold_config2").o("fold_button_status_int_sync", 65536);
        this.f567552i = iO == 262144 || iO == 65536;
        this.f567553m = eg6.h.b(new d(this));
        this.f567554n = eg6.h.b(new c(this));
    }

    /* JADX WARN: Code duplicated, block: B:191:0x04e5  */
    /* JADX WARN: Code duplicated, block: B:254:0x0767  */
    /* JADX WARN: Code duplicated, block: B:284:0x082d  */
    /* JADX WARN: Code duplicated, block: B:344:0x0a2c  */
    /* JADX WARN: Code duplicated, block: B:347:0x0a3d  */
    /* JADX WARN: Code duplicated, block: B:363:0x0a8c  */
    /* JADX WARN: Code duplicated, block: B:382:0x0b70  */
    /* JADX WARN: Code duplicated, block: B:385:0x07f2 A[EXC_TOP_SPLITTER, SYNTHETIC] */
    /* JADX WARN: Code duplicated, block: B:63:0x0150  */
    /* JADX WARN: Code duplicated, block: B:70:0x0169  */
    /* JADX WARN: Instruction removed from duplicated block: B:347:0x0a3d, please report this as an issue */
    /* JADX WARN: Type inference fix 'apply assigned field type' failed
    java.lang.UnsupportedOperationException: ArgType.getObject(), call class: class jadx.core.dex.instructions.args.ArgType$PrimitiveArg
    	at jadx.core.dex.instructions.args.ArgType.getObject(ArgType.java:596)
    	at jadx.core.dex.attributes.nodes.ClassTypeVarsAttr.getTypeVarsMapFor(ClassTypeVarsAttr.java:35)
    	at jadx.core.dex.nodes.utils.TypeUtils.replaceClassGenerics(TypeUtils.java:177)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.insertExplicitUseCast(FixTypesVisitor.java:397)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.tryFieldTypeWithNewCasts(FixTypesVisitor.java:359)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.applyFieldType(FixTypesVisitor.java:309)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.visit(FixTypesVisitor.java:94)
     */
    public final a0 d(m4 conv, a4 a4Var) {
        int i17;
        boolean z17;
        String str;
        SpannableStringBuilder spannableStringBuilder;
        ConcurrentHashMap concurrentHashMap;
        CharSequence charSequenceAppend;
        ConcurrentHashMap concurrentHashMap2;
        String str2;
        int i18;
        Context context;
        hu7 hu7Var;
        SpannableStringBuilder spannableStringBuilder2;
        String str3;
        CharSequence charSequenceFk;
        String strM;
        String str4;
        String string;
        oz0.r rVarV;
        String str5;
        String string2;
        String str6;
        String string3;
        String string4;
        String str7;
        m4 m4Var;
        m4 m4Var2;
        kotlin.jvm.internal.p.i(conv, "conv");
        String strE1 = conv.e1();
        if (strE1 == null || mj6.o0.S(strE1)) {
            Log.e(k(), "buildConvItem userName is blank");
            return null;
        }
        a0 a0Var = new a0();
        ConcurrentHashMap concurrentHashMap3 = this.f567550g;
        a0 a0Var2 = (a0) concurrentHashMap3.get(strE1);
        if (a0Var2 != null) {
            a0Var.f567499d = a0Var2.f567499d;
            a0Var.f567500e = a0Var2.f567500e;
            a0Var.f567501f = a0Var2.f567501f;
            a0Var.f567502g = a0Var2.f567502g;
            a0Var.f567503h = a0Var2.f567503h;
            a0Var.f567504i = a0Var2.f567504i;
            a0Var.f567505m = a0Var2.f567505m;
            a0Var.f567506n = a0Var2.f567506n;
            a0Var.f567507o = a0Var2.f567507o;
            a0Var.f567508p = a0Var2.f567508p;
            a0Var.f567509q = a0Var2.f567509q;
            a0Var.f567510r = a0Var2.f567510r;
            a0Var.f567511s = a0Var2.f567511s;
            a0Var.f567512t = a0Var2.f567512t;
            a0Var.f567513u = a0Var2.f567513u;
            a0Var.f567514v = a0Var2.f567514v;
            a0Var.f567515w = a0Var2.f567515w;
            a0Var.f567516x = a0Var2.f567516x;
            a0Var.f567517y = a0Var2.f567517y;
            a0Var.f567518z = a0Var2.f567518z;
            a0Var.A = a0Var2.A;
        } else {
            e(conv, a0Var, a4Var);
        }
        a0Var.f567507o = 0;
        if (hu5.c.f333834a.l(conv.R0()) == 34 && conv.N0() == 0 && !d9.J0(conv.j())) {
            String strJ = conv.j();
            if (kotlin.jvm.internal.p.d(conv.e1(), "officialaccounts") || conv.f2(2097152) || conv.f2(8388608)) {
                kotlin.jvm.internal.p.f(strJ);
                int iP = mj6.o0.P(strJ, ':', 0, false, 6, null);
                int i19 = 0;
                while (iP >= 0) {
                    i19++;
                    if (i19 > 2) {
                        break;
                    }
                    iP = mj6.o0.P(strJ, ':', iP + 1, false, 4, null);
                }
                if (i19 > 2) {
                    strJ = strJ.substring(0, iP);
                    kotlin.jvm.internal.p.h(strJ, "substring(...)");
                }
            }
            if (!new b1(strJ).f352529c) {
                a0Var.f567507o = 1;
            }
        }
        CharSequence charSequence = a0Var.f567502g;
        if (charSequence == null || mj6.o0.S(charSequence)) {
            a0Var.f567502g = f(conv);
        } else {
            if ((a0Var2 == null || (m4Var2 = a0Var2.f567499d) == null || conv.w0() != m4Var2.w0()) ? false : true) {
                if (!((a0Var2 == null || (m4Var = a0Var2.f567499d) == null || conv.W0() != m4Var.W0()) ? false : true)) {
                    a0Var.f567502g = f(conv);
                }
            } else {
                a0Var.f567502g = f(conv);
            }
        }
        int iW0 = conv.W0();
        if (iW0 == 1) {
            i17 = R.drawable.msg_state_sending;
        } else if (iW0 == 5) {
            i17 = R.drawable.msg_state_failed;
        } else if (iW0 != 8) {
            i17 = -1;
        } else {
            i17 = R.drawable.msg_state_sending;
        }
        a0Var.f567504i = i17;
        a0Var.f567508p = e2.f(conv);
        a0Var.f567509q = ((h2) ((c4) i1.v(c4.class))).Yj().M(conv);
        if (a0Var.f567511s && (a4.U4(strE1) || a4.q4(strE1) || a4.t4(strE1))) {
            a0Var.f567512t |= conv.Y0() > 0;
        }
        a0Var.f567515w = conv.f240837s2;
        hu7 hu7Var2 = new hu7();
        a0Var.f567516x = hu7Var2;
        hu7Var2.f41775d = 0;
        if (a0Var.f567507o == 1) {
            hu7Var2.f41775d = 101;
        }
        fu5.f fVar = (fu5.f) ((eg6.n) this.f567549f).getValue();
        if (((Boolean) ((eg6.n) fVar.f308448a).getValue()).booleanValue()) {
            String strE2 = conv.e1();
            if (!(strE2 == null || strE2.length() == 0)) {
                HashSet hashSet = fVar.f308449b;
                if (!hashSet.contains(conv.e1()) && !(!bn5.v.c(conv.e1()).isEmpty())) {
                    if (conv.U0() == 1) {
                        fVar.a(conv.e1(), 3);
                    } else if (conv.M0() == 1) {
                        fVar.a(conv.e1(), 4);
                    } else if (((k1) ((h5) dn5.n0.c(h5.class))).uk(conv)) {
                        fVar.a(conv.e1(), 5);
                    } else if (conv.f2(TPMediaCodecProfileLevel.HEVCHighTierLevel62)) {
                        fVar.a(conv.e1(), 13);
                    } else if (conv.a1() > 0) {
                        if (conv.a1() < 4096) {
                            fVar.a(conv.e1(), 7);
                        } else {
                            fVar.a(conv.e1(), 8);
                        }
                    } else if (conv.m0() <= 0 || (conv.Y0() <= 0 && conv.d1() <= 0)) {
                        if (conv.G0() > 0 && (conv.Y0() > 0 || conv.d1() > 0)) {
                            fVar.a(conv.e1(), 11);
                        } else if (conv.K0() == 1) {
                            fVar.a(conv.e1(), 10);
                        } else if (conv.f2(TPMediaCodecProfileLevel.HEVCMainTierLevel62) && (conv.Y0() > 0 || conv.d1() > 0)) {
                            fVar.a(conv.e1(), 12);
                        }
                    } else if (conv.m0() % 4096 > 0) {
                        fVar.a(conv.e1(), 1);
                    } else {
                        l3 l3Var = (l3) dn5.n0.c(l3.class);
                        String strE3 = conv.e1();
                        ((ww.o) l3Var).getClass();
                        if (d71.z.h(strE3) || conv.m0() >= 16777216) {
                            fVar.a(conv.e1(), 2);
                        } else {
                            fVar.a(conv.e1(), 9);
                        }
                    }
                    hashSet.add(conv.e1());
                }
            }
        }
        hu5.c cVar = hu5.c.f333834a;
        int iIntValue = ((Number) ((eg6.n) this.f567554n).getValue()).intValue();
        Context context2 = this.f567547d;
        kotlin.jvm.internal.p.i(context2, "context");
        String str8 = "getString(...)";
        if (y.f567663a.b()) {
            charSequenceAppend = cVar.n(context2, conv, a0Var, iIntValue);
            i18 = 101;
            str2 = "substring(...)";
            concurrentHashMap2 = concurrentHashMap3;
        } else {
            hu7 hu7Var3 = a0Var.f567516x;
            boolean z18 = a0Var.f567512t;
            SpannableStringBuilder spannableStringBuilder3 = new SpannableStringBuilder();
            if (conv.U0() == 1) {
                hu7Var3.f41775d = 101;
                String string5 = context2.getString(R.string.hu1);
                kotlin.jvm.internal.p.h(string5, "getString(...)");
                SpannableStringBuilder spannableStringBuilder4 = new SpannableStringBuilder(string5);
                z17 = z18;
                str = "substring(...)";
                spannableStringBuilder4.setSpan(new ForegroundColorSpan(context2.getResources().getColor(R.color.a31)), 0, spannableStringBuilder4.length(), 33);
                hu7Var3.f41776e = spannableStringBuilder4.toString();
                spannableStringBuilder3.append((CharSequence) spannableStringBuilder4);
                Log.i("MicroMsg.ConversationWithCacheAdapter", "mark remittance flag conversation: %s, flag: %s", conv.e1(), Integer.valueOf(conv.q0()));
            } else {
                z17 = z18;
                str = "substring(...)";
                if (conv.M0() == 1) {
                    hu7Var3.f41775d = 101;
                    String string6 = context2.getString(R.string.a5x);
                    kotlin.jvm.internal.p.h(string6, "getString(...)");
                    SpannableStringBuilder spannableStringBuilder5 = new SpannableStringBuilder(string6);
                    spannableStringBuilder5.setSpan(new ForegroundColorSpan(context2.getResources().getColor(R.color.a31)), 0, spannableStringBuilder5.length(), 33);
                    hu7Var3.f41776e = spannableStringBuilder5.toString();
                    spannableStringBuilder3.append((CharSequence) spannableStringBuilder5);
                    Log.i("MicroMsg.ConversationWithCacheAdapter", "mark hb flag conversation: %s", conv.e1());
                } else {
                    if (((k1) ((h5) dn5.n0.c(h5.class))).uk(conv) && ((k1) ((h5) dn5.n0.c(h5.class))).gk()) {
                        String string7 = context2.getString(R.string.nab);
                        kotlin.jvm.internal.p.h(string7, "getString(...)");
                        if (((k1) ((h5) dn5.n0.c(h5.class))).jk(conv) == 2) {
                            string7 = context2.getString(R.string.nad);
                            kotlin.jvm.internal.p.h(string7, "getString(...)");
                        }
                        SpannableStringBuilder spannableStringBuilder6 = new SpannableStringBuilder(string7);
                        spannableStringBuilder6.setSpan(new ForegroundColorSpan(context2.getResources().getColor(R.color.a31)), 0, spannableStringBuilder6.length(), 33);
                        spannableStringBuilder3.append((CharSequence) spannableStringBuilder6);
                        Log.i("MicroMsg.ConversationWithCacheAdapter", "mark ecs gift flag conversation: %s, prefix:%s", conv.e1(), string7);
                    }
                    if ((!d9.J0(conv.C0()) && conv.D0() == 0) || ((conv.m0() > 0 && (conv.Y0() > 0 || conv.d1() > 0)) || conv.G0() != 0)) {
                        concurrentHashMap = concurrentHashMap3;
                        if (cVar.l(conv.R0()) != 10000 || e2.b0(conv) || conv.K0() == 1 || conv.G0() != 0) {
                            concurrentHashMap2 = concurrentHashMap;
                            boolean z19 = z17;
                            context = context2;
                            str2 = str;
                            String str9 = "";
                            if (cVar.l(conv.R0()) == 49) {
                                et3.v0 v0Var = (et3.v0) dn5.n0.c(et3.v0.class);
                                String strB0 = conv.B0();
                                ((dt3.a) v0Var).getClass();
                                String strE = a2.e(strB0);
                                oz0.r rVarV2 = oz0.r.v(conv.j());
                                if (rVarV2 != null) {
                                    spannableStringBuilder2 = spannableStringBuilder3;
                                    int i27 = rVarV2.f420329i;
                                    hu7Var = hu7Var3;
                                    if (i27 == 4 || i27 == 5) {
                                        try {
                                            String strY0 = conv.y0();
                                            kotlin.jvm.internal.p.h(strY0, "getDigest(...)");
                                            str6 = String.format(strY0, Arrays.copyOf(new Object[]{cVar.j(conv)}, 1));
                                            kotlin.jvm.internal.p.h(str6, "format(...)");
                                        } catch (Exception e17) {
                                            Log.printErrStackTrace("MicroMsg.ConversationWithCacheAdapter", e17, "", new Object[0]);
                                            str6 = null;
                                        }
                                        String string8 = context.getString(rVarV2.f420329i == 4 ? R.string.zi : R.string.za);
                                        str3 = "getString(...)";
                                        kotlin.jvm.internal.p.h(string8, str3);
                                        StringBuilder sb7 = new StringBuilder();
                                        if (d9.J0(str6)) {
                                            str6 = string8;
                                        }
                                        sb7.append(str6);
                                        sb7.append(' ');
                                        sb7.append(rVarV2.f420317f);
                                        String string9 = sb7.toString();
                                        ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).getClass();
                                        charSequenceFk = com.tencent.mm.pluginsdk.ui.span.c0.i(context, string9, iIntValue, true);
                                    } else {
                                        if (i27 == 19) {
                                            if (d9.J0(strE)) {
                                                string3 = context.getString(R.string.xv);
                                            } else {
                                                string3 = strE + ": " + context.getString(R.string.xv);
                                            }
                                            kotlin.jvm.internal.p.f(string3);
                                            conv.n1(string3);
                                            charSequenceFk = ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context, string3, iIntValue);
                                        } else if (i27 != 40) {
                                            if (i27 == 140) {
                                                yi0.x xVar = (yi0.x) dn5.n0.c(yi0.x.class);
                                                String strK = cVar.k(rVarV2, strE);
                                                ((xi0.e) xVar).getClass();
                                                charSequenceFk = com.tencent.mm.pluginsdk.ui.span.c0.i(context, strK, iIntValue, true);
                                            }
                                        } else if (oz0.p0.a(conv.j()).f420273b == 19) {
                                            if (d9.J0(strE)) {
                                                string4 = context.getString(R.string.xv);
                                            } else {
                                                string4 = strE + ": " + context.getString(R.string.xv);
                                            }
                                            kotlin.jvm.internal.p.f(string4);
                                            conv.n1(string4);
                                            charSequenceFk = ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context, string4, iIntValue);
                                        }
                                        str3 = "getString(...)";
                                    }
                                } else {
                                    hu7Var = hu7Var3;
                                    spannableStringBuilder2 = spannableStringBuilder3;
                                }
                                str3 = "getString(...)";
                                charSequenceFk = null;
                            } else {
                                hu7Var = hu7Var3;
                                spannableStringBuilder2 = spannableStringBuilder3;
                                str3 = "getString(...)";
                                charSequenceFk = null;
                            }
                            if ((cVar.l(conv.R0()) & 65535) == 49 && (rVarV = oz0.r.v(conv.j())) != null) {
                                int i28 = rVarV.f420329i;
                                if (i28 == 6) {
                                    try {
                                        String strY1 = conv.y0();
                                        kotlin.jvm.internal.p.h(strY1, "getDigest(...)");
                                        str5 = String.format(strY1, Arrays.copyOf(new Object[]{cVar.j(conv)}, 1));
                                        kotlin.jvm.internal.p.h(str5, "format(...)");
                                    } catch (Exception e18) {
                                        Log.printErrStackTrace("MicroMsg.ConversationWithCacheAdapter", e18, "", new Object[0]);
                                        str5 = null;
                                    }
                                    string2 = context.getString(R.string.uv);
                                    kotlin.jvm.internal.p.h(string2, str3);
                                    StringBuilder sb8 = new StringBuilder();
                                    if (d9.J0(str5)) {
                                        str5 = string2;
                                    }
                                    sb8.append(str5);
                                    sb8.append(' ');
                                    sb8.append(rVarV.n());
                                    String string10 = sb8.toString();
                                    ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).getClass();
                                    charSequenceFk = com.tencent.mm.pluginsdk.ui.span.c0.i(context, string10, iIntValue, true);
                                } else if (i28 == 47) {
                                    String strY2 = conv.y0();
                                    kotlin.jvm.internal.p.f(strY2);
                                    if (mj6.o0.F(strY2, "{recver}", false) && !d9.J0(rVarV.f420350n0) && !d9.J0(strY2)) {
                                        et3.v0 v0Var2 = (et3.v0) dn5.n0.c(et3.v0.class);
                                        String str10 = rVarV.f420350n0;
                                        ((dt3.a) v0Var2).getClass();
                                        String strE4 = a2.e(str10);
                                        kotlin.jvm.internal.p.h(strE4, "getDisplayName(...)");
                                        String strW = mj6.j0.w(strY2, "{recver}", strE4, false);
                                        ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).getClass();
                                        charSequenceFk = new SpannableString(com.tencent.mm.pluginsdk.ui.span.c0.i(context, strW, iIntValue, false));
                                    }
                                } else if (i28 == 74 || i28 == 130 || i28 == 131) {
                                    String strY3 = conv.y0();
                                    kotlin.jvm.internal.p.h(strY3, "getDigest(...)");
                                    str5 = String.format(strY3, Arrays.copyOf(new Object[]{cVar.j(conv)}, 1));
                                    kotlin.jvm.internal.p.h(str5, "format(...)");
                                    string2 = context.getString(R.string.uv);
                                    kotlin.jvm.internal.p.h(string2, str3);
                                    StringBuilder sb9 = new StringBuilder();
                                    if (d9.J0(str5)) {
                                        str5 = string2;
                                    }
                                    sb9.append(str5);
                                    sb9.append(' ');
                                    sb9.append(rVarV.n());
                                    String string11 = sb9.toString();
                                    ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).getClass();
                                    charSequenceFk = com.tencent.mm.pluginsdk.ui.span.c0.i(context, string11, iIntValue, true);
                                }
                                if (kotlin.jvm.internal.p.d(conv.e1(), "notifymessage")) {
                                    String strO = cVar.o(rVarV);
                                    if (d9.I0(charSequenceFk)) {
                                        charSequenceFk = cVar.i(context, conv);
                                    }
                                    charSequenceFk = strO + ((Object) charSequenceFk);
                                }
                            }
                            String strY4 = conv.y0();
                            if (strY4 != null && mj6.j0.B(strY4, "<img src=\"original_label.png\"/>  ", false)) {
                                ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).getClass();
                                charSequenceFk = new SpannableString(com.tencent.mm.pluginsdk.ui.span.c0.i(context, strY4, iIntValue, false));
                            }
                            String strE5 = conv.e1();
                            if (kotlin.jvm.internal.p.d(strE5, "qqmail")) {
                                Object objN = i9.b().q().n(17, null);
                                kotlin.jvm.internal.p.g(objN, "null cannot be cast to non-null type kotlin.Int");
                                if (!(d9.q1((Integer) objN) == 1)) {
                                    charSequenceFk = context.getString(R.string.iwk);
                                }
                            }
                            if (kotlin.jvm.internal.p.d(strE5, "tmessage")) {
                                ra raVarP1 = ((sa) i9.b().z()).p1("@t.qq.com");
                                if (!(raVarP1 != null && raVarP1.c())) {
                                    charSequenceFk = context.getString(R.string.iwl);
                                }
                            }
                            if (conv.R0() != null && kotlin.jvm.internal.p.d(conv.R0(), "64")) {
                                charSequenceFk = conv.j();
                            }
                            if (conv.R0() == null || !(kotlin.jvm.internal.p.d(conv.R0(), "47") || kotlin.jvm.internal.p.d(conv.R0(), "1048625"))) {
                                charSequenceFk = ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context, charSequenceFk, iIntValue);
                            } else {
                                String strC = cVar.c(conv.y0());
                                if (d9.J0(strC)) {
                                    if (conv.y0() != null) {
                                        String strY5 = conv.y0();
                                        kotlin.jvm.internal.p.h(strY5, "getDigest(...)");
                                        if (mj6.o0.F(strY5, ":", false)) {
                                            String strY6 = conv.y0();
                                            kotlin.jvm.internal.p.h(strY6, "getDigest(...)");
                                            String strY7 = conv.y0();
                                            kotlin.jvm.internal.p.h(strY7, "getDigest(...)");
                                            String strSubstring = strY6.substring(0, mj6.o0.Q(strY7, ":", 0, false, 6, null));
                                            kotlin.jvm.internal.p.h(strSubstring, str2);
                                            String strY8 = conv.y0();
                                            kotlin.jvm.internal.p.h(strY8, "getDigest(...)");
                                            String strY9 = conv.y0();
                                            kotlin.jvm.internal.p.h(strY9, "getDigest(...)");
                                            String strSubstring2 = strY8.substring(mj6.o0.Q(strY9, ":", 0, false, 6, null) + 1);
                                            kotlin.jvm.internal.p.h(strSubstring2, str2);
                                            String strC2 = cVar.c(mj6.j0.w(strSubstring2, " ", "", false));
                                            if (d9.J0(strC2)) {
                                                str4 = r10;
                                            } else {
                                                String str11 = context.getString(R.string.tf) + ' ' + strC2;
                                                if (d9.J0(strSubstring)) {
                                                    charSequenceFk = ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context, strSubstring, iIntValue);
                                                    str4 = r10;
                                                } else {
                                                    SpannableStringBuilder spannableStringBuilder7 = new SpannableStringBuilder();
                                                    spannableStringBuilder7.append((CharSequence) ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context, strSubstring, iIntValue));
                                                    str4 = r10;
                                                    spannableStringBuilder7.append((CharSequence) str4);
                                                    spannableStringBuilder7.append((CharSequence) str11);
                                                    charSequenceFk = spannableStringBuilder7;
                                                }
                                            }
                                            str9 = strSubstring;
                                        }
                                    }
                                    if (d9.I0(charSequenceFk)) {
                                        string = context.getString(R.string.tf);
                                        kotlin.jvm.internal.p.h(string, str3);
                                        if (!d9.J0(str9)) {
                                            string = str9 + str4 + string;
                                        }
                                        conv.n1(string);
                                    }
                                } else {
                                    charSequenceFk = context.getString(R.string.tf) + ' ' + strC;
                                }
                                str4 = ": ";
                                if (d9.I0(charSequenceFk)) {
                                    string = context.getString(R.string.tf);
                                    kotlin.jvm.internal.p.h(string, str3);
                                    if (!d9.J0(str9)) {
                                        string = str9 + str4 + string;
                                    }
                                    conv.n1(string);
                                }
                            }
                            if (d9.I0(charSequenceFk)) {
                                if (d9.J0(conv.y0())) {
                                    strM = gn.a0.m(conv.N0(), conv.e1(), conv.j(), cVar.l(conv.R0()), context);
                                } else {
                                    int iL = cVar.l(conv.R0());
                                    if (iL == 975175729 || iL == 973078577) {
                                        strM = gn.a0.m(conv.N0(), conv.e1(), conv.j(), cVar.l(conv.R0()), context);
                                    } else {
                                        strM = cVar.i(context, conv);
                                    }
                                }
                                charSequenceFk = ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).gk(context, mj6.j0.x(strM, '\n', ' ', false, 4, null), false);
                            }
                            kotlin.jvm.internal.p.f(hu7Var);
                            str8 = str3;
                            i18 = 101;
                            charSequenceAppend = cVar.b(context, conv, a0Var, iIntValue, spannableStringBuilder2, charSequenceFk, z19, hu7Var);
                            a0Var = a0Var;
                        } else {
                            String strJ2 = conv.j();
                            kotlin.jvm.internal.p.h(strJ2, "getContent(...)");
                            if (mj6.o0.F(strJ2, "weixin://wxpay/transfer/remindrcvmsg", false)) {
                                Log.i("MicroMsg.ConversationWithCacheAdapter", "is transfer remind msg ");
                                SpannableStringBuilder spannableStringBuilderAppend = spannableStringBuilder3.append((CharSequence) " ");
                                yi0.x xVar2 = (yi0.x) dn5.n0.c(yi0.x.class);
                                String strJ3 = conv.j();
                                ((xi0.e) xVar2).getClass();
                                charSequenceAppend = spannableStringBuilderAppend.append((CharSequence) com.tencent.mm.pluginsdk.ui.span.c0.i(context2, strJ3, iIntValue, true));
                                kotlin.jvm.internal.p.h(charSequenceAppend, "append(...)");
                            } else if (conv.M0() == 1) {
                                SpannableStringBuilder spannableStringBuilderAppend2 = spannableStringBuilder3.append((CharSequence) " ");
                                yi0.x xVar3 = (yi0.x) dn5.n0.c(yi0.x.class);
                                String strJ4 = conv.j();
                                ((xi0.e) xVar3).getClass();
                                charSequenceAppend = spannableStringBuilderAppend2.append((CharSequence) com.tencent.mm.pluginsdk.ui.span.c0.i(context2, strJ4, iIntValue, true));
                                kotlin.jvm.internal.p.h(charSequenceAppend, "append(...)");
                            } else if (conv.U0() == 1) {
                                SpannableStringBuilder spannableStringBuilderAppend3 = spannableStringBuilder3.append((CharSequence) " ");
                                yi0.x xVar4 = (yi0.x) dn5.n0.c(yi0.x.class);
                                String strJ5 = conv.j();
                                ((xi0.e) xVar4).getClass();
                                charSequenceAppend = spannableStringBuilderAppend3.append((CharSequence) com.tencent.mm.pluginsdk.ui.span.c0.i(context2, strJ5, iIntValue, true));
                                kotlin.jvm.internal.p.h(charSequenceAppend, "append(...)");
                            } else {
                                yi0.x xVar5 = (yi0.x) dn5.n0.c(yi0.x.class);
                                String strJ6 = conv.j();
                                ((xi0.e) xVar5).getClass();
                                SpannableString spannableString = new SpannableString(com.tencent.mm.pluginsdk.ui.span.c0.i(context2, strJ6, iIntValue, true));
                                kotlin.jvm.internal.p.f(hu7Var3);
                                context = context2;
                                i18 = 101;
                                str2 = str;
                                concurrentHashMap2 = concurrentHashMap;
                                charSequenceAppend = cVar.b(context2, conv, a0Var, iIntValue, spannableStringBuilder3, spannableString, z17, hu7Var3);
                                a0Var = a0Var;
                                str8 = "getString(...)";
                            }
                        }
                        a0Var.f567503h = charSequenceAppend;
                        hu5.c cVar2 = hu5.c.f333834a;
                        y yVar = y.f567663a;
                        if (((Boolean) ((eg6.n) y.f567664b).getValue()).booleanValue() && a0Var.f567507o == 1 && conv.N0() == 0) {
                            String string12 = context.getString(R.string.zm);
                            kotlin.jvm.internal.p.h(string12, str8);
                            String string13 = a0Var.f567503h.toString();
                            int iU = mj6.o0.U(string13, string12, 0, false, 6, null);
                            if (iU >= 0) {
                                try {
                                    a0Var.f567516x.f41775d = i18;
                                    SpannableStringBuilder spannableStringBuilder8 = new SpannableStringBuilder(a0Var.f567503h);
                                    spannableStringBuilder8.setSpan(new ForegroundColorSpan(context.getResources().getColor(R.color.a31)), iU, spannableStringBuilder8.length(), 33);
                                    hu7 hu7Var4 = a0Var.f567516x;
                                    if (hu7Var4.f41776e == null) {
                                        String strSubstring3 = string13.substring(iU);
                                        kotlin.jvm.internal.p.h(strSubstring3, str2);
                                        hu7Var4.f41776e = strSubstring3;
                                    } else {
                                        StringBuilder sb10 = new StringBuilder();
                                        sb10.append(hu7Var4.f41776e);
                                        String strSubstring4 = string13.substring(iU);
                                        kotlin.jvm.internal.p.h(strSubstring4, str2);
                                        sb10.append(strSubstring4);
                                        hu7Var4.f41776e = sb10.toString();
                                    }
                                    a0Var.f567503h = spannableStringBuilder8;
                                } catch (Exception e19) {
                                    str7 = null;
                                    Log.printErrStackTrace("MicroMsg.ConversationWithCacheAdapter", e19, null, new Object[0]);
                                }
                            }
                            str7 = null;
                        } else {
                            str7 = null;
                        }
                        conv.k1(str7);
                        conv.n1(str7);
                        conv.f240838t2 = true;
                        a0Var.A = com.tencent.mm.ui.conversation.c4.b(conv);
                        a0Var.f567499d = conv;
                        kotlin.jvm.internal.p.f(strE1);
                        concurrentHashMap2.put(strE1, a0Var);
                        return a0Var;
                    }
                    hu7Var3.f41775d = 101;
                    spannableStringBuilder = new SpannableStringBuilder(context2.getString(R.string.gqa));
                    concurrentHashMap = concurrentHashMap3;
                    spannableStringBuilder.setSpan(new ForegroundColorSpan(context2.getResources().getColor(R.color.a31)), 0, spannableStringBuilder.length(), 33);
                    hu7Var3.f41776e = spannableStringBuilder.toString();
                    if (!d9.J0(conv.C0())) {
                        spannableStringBuilder.append((CharSequence) " ").append((CharSequence) ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context2, conv.C0(), iIntValue));
                    }
                    charSequenceAppend = spannableStringBuilder3.append((CharSequence) spannableStringBuilder);
                    kotlin.jvm.internal.p.h(charSequenceAppend, "append(...)");
                    concurrentHashMap2 = concurrentHashMap;
                    str2 = str;
                    i18 = 101;
                }
            }
            if (!d9.J0(conv.C0())) {
                hu7Var3.f41775d = 101;
                spannableStringBuilder = new SpannableStringBuilder(context2.getString(R.string.gqa));
                concurrentHashMap = concurrentHashMap3;
                spannableStringBuilder.setSpan(new ForegroundColorSpan(context2.getResources().getColor(R.color.a31)), 0, spannableStringBuilder.length(), 33);
                hu7Var3.f41776e = spannableStringBuilder.toString();
                if (!d9.J0(conv.C0())) {
                    spannableStringBuilder.append((CharSequence) " ").append((CharSequence) ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context2, conv.C0(), iIntValue));
                }
                charSequenceAppend = spannableStringBuilder3.append((CharSequence) spannableStringBuilder);
                kotlin.jvm.internal.p.h(charSequenceAppend, "append(...)");
            } else {
                hu7Var3.f41775d = 101;
                spannableStringBuilder = new SpannableStringBuilder(context2.getString(R.string.gqa));
                concurrentHashMap = concurrentHashMap3;
                spannableStringBuilder.setSpan(new ForegroundColorSpan(context2.getResources().getColor(R.color.a31)), 0, spannableStringBuilder.length(), 33);
                hu7Var3.f41776e = spannableStringBuilder.toString();
                if (!d9.J0(conv.C0())) {
                    spannableStringBuilder.append((CharSequence) " ").append((CharSequence) ((xi0.e) ((yi0.x) dn5.n0.c(yi0.x.class))).fk(context2, conv.C0(), iIntValue));
                }
                charSequenceAppend = spannableStringBuilder3.append((CharSequence) spannableStringBuilder);
                kotlin.jvm.internal.p.h(charSequenceAppend, "append(...)");
            }
            concurrentHashMap2 = concurrentHashMap;
            str2 = str;
            i18 = 101;
        }
        context = context2;
        a0Var.f567503h = charSequenceAppend;
        hu5.c cVar3 = hu5.c.f333834a;
        y yVar2 = y.f567663a;
        if (((Boolean) ((eg6.n) y.f567664b).getValue()).booleanValue()) {
            str7 = null;
        } else {
            str7 = null;
        }
        conv.k1(str7);
        conv.n1(str7);
        conv.f240838t2 = true;
        a0Var.A = com.tencent.mm.ui.conversation.c4.b(conv);
        a0Var.f567499d = conv;
        kotlin.jvm.internal.p.f(strE1);
        concurrentHashMap2.put(strE1, a0Var);
        return a0Var;
    }

    public final void e(m4 conv, a0 convItem, a4 a4Var) {
        kotlin.jvm.internal.p.i(conv, "conv");
        kotlin.jvm.internal.p.i(convItem, "convItem");
        String strE1 = conv.e1();
        boolean z17 = true;
        if (a4Var == null) {
            kotlin.jvm.internal.p.f(strE1);
            a4Var = i1.a() ? ((h2) ((c4) i1.v(c4.class))).Tj().n(strE1, true) : null;
        }
        if (a4Var != null) {
            convItem.f567506n = a4Var.J1;
            convItem.f567505m = (int) a4Var.Q2;
        } else {
            convItem.f567506n = -1;
            convItem.f567505m = -1;
        }
        convItem.f567513u = a4Var != null;
        if (a4Var != null) {
            a4Var.E2();
        }
        convItem.f567514v = a4Var != null && a4Var.T == 0;
        boolean zY4 = a4.Y4(strE1);
        convItem.f567510r = zY4;
        convItem.f567512t = zY4 && convItem.f567514v;
        et3.v0 v0Var = (et3.v0) dn5.n0.c(et3.v0.class);
        boolean z18 = convItem.f567510r;
        ((dt3.a) v0Var).getClass();
        String strD = a2.d(a4Var, strE1, z18);
        convItem.f567501f = strD;
        boolean z19 = convItem.f567510r;
        Context context = this.f567547d;
        if (z19 && d9.J0(strD)) {
            convItem.f567500e = context.getString(R.string.b5v);
        } else {
            if (strE1 != null && mj6.j0.r(strE1, "conversationboxservice", true)) {
                convItem.f567500e = context.getString(R.string.fu1);
            } else {
                boolean zQ4 = a4.q4(a4Var != null ? a4Var.Y0() : null);
                eg6.g gVar = this.f567553m;
                if (zQ4) {
                    ya1.b0 b0Var = (ya1.b0) dn5.n0.c(ya1.b0.class);
                    String str = convItem.f567501f;
                    ((Number) ((eg6.n) gVar).getValue()).intValue();
                    ((r2) b0Var).getClass();
                    convItem.f567500e = com.tencent.mm.pluginsdk.ui.span.c0.j(context, str);
                } else {
                    yi0.x xVar = (yi0.x) dn5.n0.c(yi0.x.class);
                    String str2 = convItem.f567501f;
                    float fIntValue = ((Number) ((eg6.n) gVar).getValue()).intValue();
                    ((xi0.e) xVar).getClass();
                    convItem.f567500e = com.tencent.mm.pluginsdk.ui.span.c0.o(context, str2, fIntValue);
                }
            }
        }
        convItem.f567511s = a4Var != null && e2.T(a4Var);
        convItem.A = com.tencent.mm.ui.conversation.c4.b(conv);
        if (!a4.u4(conv.e1()) && !e2.F(conv.e1())) {
            z17 = false;
        }
        convItem.f567517y = z17;
        if (!a4.q4(conv.e1()) || a4Var == null) {
            return;
        }
        String strJk = ((r2) ((ya1.b0) dn5.n0.c(ya1.b0.class))).jk(a4Var.N0(), a4Var.F0());
        if (strJk == null) {
            strJk = "";
        }
        if (d9.J0(strJk)) {
            return;
        }
        if (kotlin.jvm.internal.p.d("3552365301", a4Var.N0())) {
            strJk = "@".concat(strJk);
        }
        convItem.f567518z = strJk;
    }

    public final CharSequence f(m4 conv) {
        kotlin.jvm.internal.p.i(conv, "conv");
        int iW0 = conv.W0();
        Context context = this.f567547d;
        if (iW0 == 1) {
            String string = context.getString(R.string.gqx);
            kotlin.jvm.internal.p.h(string, "getString(...)");
            return string;
        }
        if (conv.w0() == Database.DictDefaultMatchValue) {
            return "";
        }
        CharSequence charSequenceF = m1.f(context, conv.w0(), true, y.f567663a.a());
        kotlin.jvm.internal.p.h(charSequenceF, "formatTimeInList(...)");
        return charSequenceF;
    }

    public final o0 g(n0 request) throws Throwable {
        boolean z17;
        long jF0;
        kotlin.jvm.internal.p.i(request, "request");
        long jNanoTime = System.nanoTime();
        ArrayList arrayList = new ArrayList();
        il5.d dVar = j2.W;
        il5.m mVarM = dVar.m();
        int iO = p4.R("message_fold_config2").o("fold_button_status_int_sync", 65536);
        if (iO == 262144 || iO == 65536) {
            mVarM = mVarM.c(dVar.j("message_fold"));
        }
        bn5.x xVar = bn5.y.f22842a;
        String[] FILTER_ARRAY_MAIN = e2.f411297d;
        kotlin.jvm.internal.p.h(FILTER_ARRAY_MAIN, "FILTER_ARRAY_MAIN");
        il5.m mVarE = xVar.e(FILTER_ARRAY_MAIN);
        if (mVarE != null) {
            mVarM = mVarM.d(mVarE);
        }
        il5.i0 i0VarJ = j();
        il5.d dVar2 = j2.T;
        i0VarJ.f343519d = dVar2.w(Long.valueOf(request.f567600c)).d(mVarM);
        i0VarJ.f343521f = fg6.c0.c(new bn5.w());
        i0VarJ.c(request.f567601d, 0);
        il5.l0 l0VarA = i0VarJ.a();
        eg6.g gVar = this.f567548e;
        List listK = l0VarA.k(((mr0.l) ((eg6.n) gVar).getValue()).K5(), m4.class);
        ArrayList arrayList2 = (ArrayList) listK;
        boolean z18 = arrayList2.size() >= request.f567601d;
        if (z18 && ((m4) fg6.o0.X(listK)).F0() == ((m4) fg6.o0.i0(listK)).F0()) {
            Log.w(k(), "all flag is same, count: " + arrayList2.size() + ", flag: " + ((m4) fg6.o0.X(listK)).F0());
            il5.i0 i0VarJ2 = j();
            i0VarJ2.f343519d = mVarM.d(dVar2.i(Long.valueOf(((m4) fg6.o0.X(listK)).F0())));
            listK = i0VarJ2.a().k(((mr0.l) ((eg6.n) gVar).getValue()).K5(), m4.class);
            z17 = true;
        } else {
            z17 = false;
        }
        ArrayList arrayList3 = new ArrayList();
        for (Object obj : listK) {
            if (!this.f567551h.contains(((m4) obj).e1())) {
                arrayList3.add(obj);
            }
        }
        ArrayList arrayList4 = new ArrayList(fg6.e0.q(arrayList3, 10));
        Iterator it = arrayList3.iterator();
        while (it.hasNext()) {
            arrayList4.add(((m4) it.next()).e1());
        }
        HashMap map = new HashMap();
        ArrayList arrayList5 = new ArrayList();
        Iterator it6 = ((ArrayList) wk5.b.c(arrayList4, 100)).iterator();
        while (it6.hasNext()) {
            List list = (List) it6.next();
            il5.i0 i0VarI = f2.Z1.i();
            i0VarI.f343519d = f2.f476971b2.l(list);
            for (a4 a4Var : (ArrayList) i0VarI.a().k(i1.x().f357956f, a4.class)) {
                String strY0 = a4Var.Y0();
                kotlin.jvm.internal.p.h(strY0, "getUsername(...)");
                map.put(strY0, a4Var);
                it6 = it6;
            }
            Iterator it7 = it6;
            Iterator it8 = list.iterator();
            while (it8.hasNext()) {
                arrayList5.add(map.get((String) it8.next()));
            }
            it6 = it7;
        }
        if (arrayList3.size() != arrayList5.size()) {
            Log.e(k(), "getConvList: may getContact error, size mismatch");
        }
        int size = arrayList3.size();
        for (int i17 = 0; i17 < size; i17++) {
            a0 a0VarD = d((m4) arrayList3.get(i17), (a4) arrayList5.get(i17));
            if (a0VarD == null) {
                a0VarD = new a0();
                a0VarD.f567499d = (m4) arrayList3.get(i17);
            }
            arrayList.add(a0VarD);
        }
        long jNanoTime2 = System.nanoTime() - jNanoTime;
        Log.i(k(), "getConvList " + request.f567598a + " flag=" + request.f567600c + ", pageSize=" + request.f567601d + ", result=" + arrayList.size() + ", cost=" + jNanoTime2);
        o0 o0Var = new o0(request);
        o0Var.f567607c = z18;
        o0Var.f567606b = arrayList;
        if (z17) {
            jF0 = ((m4) fg6.o0.i0(listK)).F0() - 1;
        } else {
            m4 m4Var = (m4) fg6.o0.k0(listK);
            jF0 = m4Var != null ? m4Var.F0() : 0L;
        }
        o0Var.f567608d = jF0;
        return o0Var;
    }

    public final a0 h(String username) {
        kotlin.jvm.internal.p.i(username, "username");
        il5.m mVarJ = j2.L.j(username);
        bn5.x xVar = bn5.y.f22842a;
        String[] FILTER_ARRAY_MAIN = e2.f411297d;
        kotlin.jvm.internal.p.h(FILTER_ARRAY_MAIN, "FILTER_ARRAY_MAIN");
        il5.m mVarE = xVar.e(FILTER_ARRAY_MAIN);
        if (mVarE != null) {
            mVarJ = mVarJ.d(mVarE);
        }
        il5.i0 i0VarI = j2.K.i();
        i0VarI.f343519d = mVarJ;
        m4 m4Var = (m4) i0VarI.a().o(((mr0.l) ((eg6.n) this.f567548e).getValue()).K5(), m4.class);
        if (m4Var != null) {
            return d(m4Var, null);
        }
        return null;
    }

    public abstract List i();

    public final il5.i0 j() {
        return j2.K.h(fg6.d0.i(j2.M, j2.N, j2.P, j2.Q, j2.L, j2.R, j2.S, j2.T, j2.U, j2.V, j2.X, j2.Y, j2.Z, j2.f477949p0, j2.f477944l1, j2.f477950p1, j2.H1, j2.I1, j2.W));
    }

    public abstract String k();

    public final boolean l(a0 a0Var) {
        m4 m4Var;
        if (a0Var == null || (m4Var = a0Var.f567499d) == null) {
            return false;
        }
        return kotlin.jvm.internal.p.d(m4Var.T0(), "message_fold") || d9.J0(m4Var.T0());
    }
}
