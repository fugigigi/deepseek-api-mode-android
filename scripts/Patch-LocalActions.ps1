#requires -Version 7
# Dot-sourced after the Build-ApiMode entry guards, host 2.8.0 (297).
& {
    $click = 'public final v()Ljava/lang/Object;'
    $action = 'public final j(Ljava/lang/Object;)Ljava/lang/Object;'
    $screen = "$hooks->localActionScreen(Ljava/lang/Object;)Z"
    $row = "$hooks->localRow(Ljava/lang/Object;)Z"
    # Allow debug directives between instructions, without crossing labels or code.
    $gap = '(?:\s*\.line \d+)*\s*'

    # Title reload. p0 (v12) now holds g72. v1 is dead before the title metric.
    Patch 'smali\s62.smali' $click "(?m)^(    check-cast p0, Lg72;)(?=${gap}iget-object v0, v0, Lat;->a:Ljava/lang/String;${gap}const-string v1, `"session_title`")" @"
`${1}
    invoke-static {p0}, $screen
    move-result v1
    if-eqz v1, :apk2_title_official
    sget-object v1, Lqjb;->a:Lqjb;
    return-object v1
    :apk2_title_official
"@
    # Message-list retry. v2=g72, p0(v11)=at. The same callback retries a failed
    # navigation via bf2.t or dispatches manual_reload. v3 is defined again below.
    Patch 'smali\m4.smali' $click "(?m)^(    check-cast p0, Lat;)(?=${gap}instance-of v3, v0, Lje2;)" @"
`${1}
    invoke-static {v2}, $screen
    move-result v3
    if-eqz v3, :apk2_retry_official
    sget-object v3, Lqjb;->a:Lqjb;
    return-object v3
    :apk2_retry_official
"@

    # Copy and entering text selection. These methods only report metrics.
    Guard 'smali\by1.smali' 'public final f(Lzr;Ljava/lang/String;)V' '8' "invoke-static {p1}, $row"
    Guard 'smali\by1.smali' 'public final n(Lzr;)V' '9' "invoke-static {p1}, $row"

    # Pin footer ownership on click, before launching the copy coroutine. Its
    # nullable reporter survives mk.w's continuation clone and mode switches.
    # a50.v: v17=row, v16=reporter, v0 dead after wc3.a. mk.y writes the
    # clipboard before testing the reporter. :goto_3d returns the original Unit.
    Patch 'smali\a50.smali' $click '(?m)^(    invoke-virtual/range \{v17 \.\. v17\}, Lzr;->j\(\)Ljava/lang/String;)' @"
    invoke-static/range {v17 .. v17}, $row
    move-result v0
    if-eqz v0, :apk2_copy_text
    const/16 v16, 0x0
    :apk2_copy_text
`${1}
"@
    Patch 'smali\mk.smali' 'public final y(Ljava/lang/Object;)Ljava/lang/Object;' "(?m)^(    check-cast v0, Lby1;)(?=${gap}check-cast v9, Lzr;${gap}const-string v1, `"footer`")" "`${1}$nl    if-eqz v0, :goto_3d"

    # All ay1 variants are reporting callbacks (copy, select all, expand shown).
    # Remember ownership while the menu is composed so a delayed callback still
    # respects the original row after a switch. p3 is free once its tag is stored.
    Patch 'smali\ay1.smali' 'public synthetic constructor <init>(Lby1;Lzr;I)V' '(?m)^(    iput p3, p0, Lay1;->a:I)' @"
`${1}
    invoke-static {p2}, $row
    move-result p3
    if-eqz p3, :apk2_capture_reporter
    const/4 p1, 0x0
    :apk2_capture_reporter
"@
    Patch 'smali\ay1.smali' $click '(?m)^(    iget v0, p0, Lay1;->a:I)' @"
    iget-object v0, p0, Lay1;->b:Lby1;
    if-nez v0, :apk2_menu_metric
    sget-object v0, Lqjb;->a:Lqjb;
    return-object v0
    :apk2_menu_metric
`${1}
"@
    Patch 'smali\c6.smali' $click "(?m)^(    :pswitch_15${gap}iget-object v0, p0, Lc6;->b:Ljava/lang/Object;${gap}check-cast v0, Lby1;${gap}iget-object v1, p0, Lc6;->c:Ljava/lang/Object;${gap}check-cast v1, Lzr;)" @"
`${1}
    invoke-static {v1}, $row
    move-result v2
    if-eqz v2, :apk2_selection_menu_official
    sget-object v2, Lqjb;->a:Lqjb;
    return-object v2
    :apk2_selection_menu_official
"@

    # USER long-press has already opened the menu (c87.d). :cond_1 returns Unit.
    Patch 'smali\q7.smali' $action "(?m)^(    if-eqz v1, :cond_1)(?=${gap}invoke-virtual \{v0\}, Lzr;->w\(\)I)" @"
`${1}
    invoke-static {v0}, $row
    move-result v1
    if-nez v1, :cond_1
"@
    # ASSISTANT c40 captured only an id. Bind the decision at j40.a's shared
    # remember-hit/miss join so a reused callback gets its current row. p2 is
    # the untouched zr (v89), v6 holds c40, and v0 is dead here.
    Patch 'smali\c40.smali' '' '(?m)^(# instance fields)\r?$' "`${1}$nl.field public apk2LocalMenu:Z"
    Patch 'smali\j40.smali' 'public static final a(ILgn6;Lzr;Lal7;Lat;ZLxy4;Lxy4;Lxy4;Lxy4;Lld7;Lem7;Lh25;I)V' "(?m)^(    :goto_5a${gap}move-object v6, v0)(?=${gap}check-cast v6, Lxy4;)" @"
`${1}
    check-cast v6, Lc40;
    invoke-static/range {p2 .. p2}, $row
    move-result v0
    iput-boolean v0, v6, Lc40;->apk2LocalMenu:Z
"@
    # c40.j: p0=v21. c87.d already opened the menu. :cond_7 returns Unit.
    Patch 'smali\c40.smali' $action "(?m)^(    if-eqz v0, :cond_7)(?=${gap}sget-object v0, Ljg2;->Companion:Lig2;)" @"
`${1}
    move-object/from16 v0, p0
    iget-boolean v0, v0, Lc40;->apk2LocalMenu:Z
    if-nez v0, :cond_7
"@
}
