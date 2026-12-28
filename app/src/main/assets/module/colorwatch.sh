#!/system/bin/sh
# Oxydian Theme - controllo dei colori di sistema (Android 16/17 e OxygenOS)
# Quando SystemUI riparte (anche per un crash) il sistema rifa' i suoi colori automatici (neutral/accent/dynamic) e li mette
# in cima, sopra quelli scelti nel Theme: l'accento sparisce dai tasti rapidi, dal chip di Telefono ecc. Qui si controlla quando
# cambia il processo di SystemUI (e ogni tanto, vedi sotto) e, se serve, si rimettono i colori del Theme davanti (spegne e riaccende i suoi colori: solo cosi' tornano in cima).
#  - Android puro: gli overlay "oxyfix" li rifa' fixedcolors.sh.
#  - OxygenOS: bastano il tema di sistema del Theme (DS_SYS) e gli "oxyfix" (una quindicina di overlay, 2 secondi). Gli ObsidianComponent*
#    (decine) NON si toccano: riaccenderli tutti blocca SystemUI e puo' innescare un ciclo di riavvii.
MODDIR=${0%/*}
OPLUS=$(getprop ro.build.version.oplusrom)
lastfix=0
LOG=/data/local/tmp/oxydian_theme.log
last=$(pidof com.android.systemui)

# Android puro: vero se i colori del sistema (com.android.systemui:neutral/accent/dynamic) stanno sopra l'ultimo oxyfix del Theme.
# Non basta guardare l'ultimo overlay in lista: in cima possono esserci gli stili delle icone (wifibar_a, signalbar_a).
sys_in_front() {
  l=$(cmd overlay list --user 0 android 2>/dev/null | grep '^\[x\]')
  a=$(echo "$l" | grep -n 'com.android.shell:oxyfix' | tail -1 | cut -d: -f1)
  b=$(echo "$l" | grep -n 'com.android.systemui:' | tail -1 | cut -d: -f1)
  [ -n "$a" ] && [ -n "$b" ] && [ "$b" -gt "$a" ]
}

# colori del Theme in cima (OxygenOS): solo DS_SYS e gli oxyfix
repair_oos() {
  # gli oxyfix hanno bersagli diversi (android e SystemUI): si prendono tutti quelli accesi (quelli spenti sono colori
  # non piu' scelti: riaccenderli li farebbe tornare)
  L="OxydianThemeComponentDS_SYS.overlay $(cmd overlay list --user 0 2>/dev/null | grep '^\[x\]' | grep -o 'com.android.shell:oxyfix[0-9]*' | tr '\n' ' ')"
  for o in $L; do cmd overlay disable --user 0 "$o" >/dev/null 2>&1; done
  for o in $L; do cmd overlay enable --user 0 "$o" >/dev/null 2>&1; done
}

# Android puro: controllo periodico leggero (ogni 30 secondi) oltre a quello dopo ogni riavvio di SystemUI: se i colori del sistema
# stanno davanti a quelli del Theme (il sistema li rimette anche molto dopo l'avvio) si riportano davanti, al massimo una volta al minuto
if [ -z "$OPLUS" ] && [ -f "$MODDIR/fixedcolors.sh" ]; then
  (
    while true; do
      sleep 30
      now=$(date +%s)
      [ $((now - lastfix)) -lt 60 ] && continue
      if sys_in_front; then
        echo "colorwatch: controllo periodico, colori del sistema sopra quelli del Theme, li rimetto $(date)" >> "$LOG"
        sh "$MODDIR/fixedcolors.sh" >> "$LOG" 2>&1
        lastfix=$(date +%s)
      fi
    done
  ) &
fi

# OxygenOS: il sistema rifa' i suoi colori anche senza riavviare SystemUI (per es. usando l'editor della schermata di blocco):
# si controlla ogni 10 secondi (sleep non sveglia il telefono). Se dopo 3 riparazioni di fila i colori restano coperti si smette,
# finche' non tornano a posto da soli, per non ridisegnare le app all'infinito.
oos_covered() {
  sys_in_front && return 0
  l=$(cmd overlay list --user 0 android 2>/dev/null | grep '^\[x\]')
  dsn=$(echo "$l" | grep -n 'OxydianThemeComponentDS_SYS' | head -1 | cut -d: -f1)
  sun=$(echo "$l" | grep -n 'com.android.systemui:dynamic' | head -1 | cut -d: -f1)
  [ -n "$dsn" ] && [ -n "$sun" ] && [ "$dsn" -lt "$sun" ]
}
if [ -n "$OPLUS" ]; then
  (
    tries=0
    while true; do
      sleep 10
      if ! oos_covered; then tries=0; continue; fi
      [ $tries -ge 3 ] && continue
      tries=$((tries+1))
      echo "colorwatch: controllo periodico, colori del sistema sopra quelli del Theme, li rimetto $(date)" >> "$LOG"
      repair_oos >> "$LOG" 2>&1
      sleep 20
    done
  ) &
fi

while true; do
  sleep 2
  pid=$(pidof com.android.systemui)
  [ -n "$pid" ] && [ "$pid" != "$last" ] || continue
  last=$pid
  echo "colorwatch: nuovo SystemUI rilevato $(date)" >> "$LOG"
  # al massimo una riparazione ogni 60 secondi (un ciclo di riavvii di SystemUI non deve ripetersi all'infinito): se e' troppo presto si aspetta, senza saltarla
  now=$(date +%s)
  wait=$((60 - (now - lastfix)))
  [ $wait -gt 0 ] && sleep $wait
  pid=$(pidof com.android.systemui); [ -n "$pid" ] && last=$pid
  # SystemUI rifa' i suoi colori in pochi secondi. OxygenOS: si lascia prima finire l'avvio (4 s) e poi si controlla ogni secondo per 40;
  # Android puro: si controlla ogni secondo per 20. Appena quelli del sistema stanno davanti, si rimettono quelli del Theme.
  # Android puro: il sistema a volte rimette i suoi colori piu' tardi di 20 secondi (verificato su RisingOS): si controlla per 60
  if [ -n "$OPLUS" ]; then step=1; max=40; sleep 4; else step=1; max=60; [ -f "$MODDIR/fixedcolors.sh" ] || continue; fi
  n=0
  fixes=0
  while [ $n -lt $max ]; do
    sleep $step
    n=$((n+1))
    list=$(cmd overlay list --user 0 android 2>/dev/null | grep '^\[x\]')
    top=$(echo "$list" | tail -1)
    bad=0
    case "$top" in *com.android.systemui:*) bad=1;; esac
    # Android puro: i colori del sistema possono stare sopra gli oxyfix anche con gli stili delle icone in cima alla lista
    if [ "$bad" = 0 ] && [ -z "$OPLUS" ] && sys_in_front; then bad=1; top="com.android.systemui:* sopra gli oxyfix"; fi
    # OxygenOS: puo' stare in cima un oxyfix ma il tema di sistema (DS_SYS) sotto i colori del sistema: va rimesso sopra anche in quel caso
    if [ "$bad" = 0 ] && [ -n "$OPLUS" ]; then
      dsn=$(echo "$list" | grep -n 'OxydianThemeComponentDS_SYS' | head -1 | cut -d: -f1)
      sun=$(echo "$list" | grep -n 'com.android.systemui:dynamic' | head -1 | cut -d: -f1)
      [ -n "$dsn" ] && [ -n "$sun" ] && [ "$dsn" -lt "$sun" ] && bad=1
    fi
    # anche tra gli overlay di SystemUI: il tema di SystemUI (DS_SUT) riacceso dopo gli oxyfix delle icone di stato li copre
    if [ "$bad" = 0 ]; then
      lsu=$(cmd overlay list --user 0 com.android.systemui 2>/dev/null | grep '^\[x\]')
      if echo "$lsu" | grep -q oxyfix && ! echo "$lsu" | tail -1 | grep -q oxyfix; then bad=1; top=$(echo "$lsu" | tail -1); fi
    fi
    case "$bad" in
      1)
        lastfix=$(date +%s)
        echo "colorwatch: colori del sistema davanti a quelli del Theme ($top), li rimetto $(date)" >> "$LOG"
        if [ -n "$OPLUS" ]; then repair_oos >> "$LOG" 2>&1; else sh "$MODDIR/fixedcolors.sh" >> "$LOG" 2>&1; fi
        # il sistema puo' rifare i suoi colori ancora dopo: si continua a controllare per un altro giro (al massimo 3 riparazioni)
        fixes=$((fixes+1))
        [ $fixes -ge 3 ] && break
        n=0;;
    esac
  done
done
