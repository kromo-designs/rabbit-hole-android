# Third-party notices

Rabbithole is a modified build of **Winlator** by brunodev85
(<https://github.com/brunodev85/winlator>, GNU LGPL 2.1, see [LICENSE](LICENSE)). The prebuilt runtime
archives in `app-source/app/src/main/assets` come from Winlator. The only change to them is that the
install path `com.winlator` is renamed to `com.subahibi` (`tools/rebrand_assets.py`). Their sources are
available from the Winlator project and the upstream projects:

| Component | Licence | Source |
|---|---|---|
| Wine | LGPL 2.1+ | https://gitlab.winehq.org/wine/wine |
| Box64 | MIT | https://github.com/ptitSeb/box64 |
| Mesa (Turnip, VirGL) | MIT | https://gitlab.freedesktop.org/mesa/mesa |
| DXVK | zlib | https://github.com/doitsujin/dxvk |
| glibc and other GNU/Linux libraries in the rootfs | LGPL / GPL | https://www.gnu.org/software/ |
| PulseAudio | LGPL 2.1 | https://www.freedesktop.org/wiki/Software/PulseAudio/ |

Other material:

| Item | Licence |
|---|---|
| CompressedBG v2 decoding (`BgiCodec.java`, `tools/cbg.py`): follows GARbro's ImageCBG.cs by morkt | MIT |
| Roboto, Noto Sans CJK, Liberation Serif (`fonts-src/`, the built SubahibiGothic font) | SIL Open Font License 1.1 |
| IPAMincho / IPAPMincho (`ipam.ttf`, `ipamp.ttf`) | IPA Font License 1.0 |
| Launcher fallback banner, RABBITHOLE wordmark (`tools/make_graphics.py`), rabbit icon (`tools/icon/RabbitIcon.java`, `docs/icon.png`), kromo.designs logo | © kromo.designs |

The licence texts for the fonts sit next to them in `app-source/app/src/main/assets/subahibi/fonts/` and
`fonts-src/`.

*Subarashiki Hibi ~Furenzoku Sonzai~* is © KeroQ. The English translation is by the Oneline team. No part
of either is included in the released APK. The one exception in this repository is the background of `docs/banner.png`
and `docs/social-preview.png`: a crop of the game's "Down the Rabbit-Hole" chapter card, shown on this page
for identification only. The
launcher's banner is read from the player's own game files at run time.
