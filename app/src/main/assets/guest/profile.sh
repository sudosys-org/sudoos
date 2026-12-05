# SudoOS environment
export LANG=${LANG:-C.UTF-8}
export TMPDIR=/tmp
export MOZ_FAKE_NO_SANDBOX=1 MOZ_SHM_NO_SEALS=1  # Firefox/Thunderbird tabs crash under proot without these
case $- in *i*)
  if [ -z "$SUDOOS_GREETED" ]; then
    export SUDOOS_GREETED=1
    printf '\033[1;38;2;233;110;0mSudoOS\033[0m by SudoSys  ·  Ubuntu 24.04 LTS on Android\n'
    [ -f /etc/sudoos-desktop-installed ] || printf 'Tip: run \033[1msudoos-install-desktop\033[0m to set up the XFCE desktop.\n'
    printf '\n'
  fi
;; esac
