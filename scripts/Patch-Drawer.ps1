# Preserve the host batch-selection snapshot. Only project local rows for normal browsing.
Patch 'smali\c6.smali' 'public final v()Ljava/lang/Object;' '(?ms)^    :cond_7\r?\n    new-instance p0, Lvn2;\s*\.line 314\s*\.line 315\s*invoke-direct \{p0, v1\}, Lvn2;-><init>\(Ljava/util/List;\)V' @'
    :cond_7
    invoke-static {v1}, LApk2Drawer;->groups(Ljava/util/List;)Lvn2;
    move-result-object p0
'@
Patch 'smali\b72.smali' 'public static final d(Lbf2;Ljava/util/List;Lpe2;Lao2;Lt04;JLby1;Lvy4;Lvy4;Lh25;I)V' 'invoke-interface \{v5\}, Ljava/util/Collection;->isEmpty\(\)Z' 'invoke-static {v5}, LApk2Drawer;->empty(Ljava/util/Collection;)Z'
Patch 'smali\un2.smali' '' 'Lsz6;->g\(Lat;ZZLu4a;ZLvy4;Lvy4;Lxy4;Lvy4;Lxy4;Lvy4;Lem7;Lh25;I\)V' 'LApk2Drawer;->row(Lat;ZZLu4a;ZLvy4;Lvy4;Lxy4;Lvy4;Lxy4;Lvy4;Lem7;Lh25;I)V'
Patch 'smali\zh3.smali' '' 'Ln27;->h\(Ljava/lang/String;JLem7;ZLvy4;Lvy4;Llz4;Lh25;II\)V' 'LApk2Drawer;->header(Ljava/lang/String;JLem7;ZLvy4;Lvy4;Llz4;Lh25;II)V'
# The same close-drawer callback runs for both sources, including the underlying official chat.
Patch 'smali\s61.smali' '' '(?m)^    new-instance v3, Lwd2;' @'
    invoke-static {v1}, LApk2Hooks;->drawerSelect(Lat;)Z
    move-result v3
    if-nez v3, :apk2_close_drawer
    new-instance v3, Lwd2;
'@
Patch 'smali\s61.smali' '' '(?m)^(    invoke-virtual \{v0, v3\}, Lbf2;->n\(Lae2;\)V)' @'

$1
    :apk2_close_drawer
'@
# Intercept only the content of the anchored popup belonging to a local item.
Patch 'smali\qr.smali' 'public final q(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;' '(?m)^(    if-eqz v10, :cond_10)\r?\n(?=\s*\.line 386)' @'
$1
    invoke-static {v3, v1, v14}, LApk2Drawer;->menu(Lat;Lc87;Lh25;)Z
    move-result v10
    if-eqz v10, :apk2_official_menu
    sget-object v0, Lqjb;->a:Lqjb;
    return-object v0
    :apk2_official_menu
'@
