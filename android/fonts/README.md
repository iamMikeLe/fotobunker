# Bundled fonts

Inter, Space Grotesk and Fraunces, all under the SIL Open Font License 1.1 (the licence texts are in this
folder). They are bundled in `app/src/main/res/font/` because downloadable fonts need Google Play Services.

The files are trimmed to keep the app small (about 140 KB together): Latin and Latin-1 characters only,
Inter at weights 400 to 600 without its optical-size axis, Space Grotesk at weights 500 to 600, and
Fraunces as a single static weight 600 instance (the sand theme's heading). Made from the Google Fonts
variable fonts with fontTools:

```text
fonttools varLib.instancer Inter[opsz,wght].ttf opsz=14 wght=400:600
fonttools varLib.instancer SpaceGrotesk[wght].ttf wght=500:600
fonttools varLib.instancer Fraunces[SOFT,WONK,opsz,wght].ttf SOFT=0 WONK=0 opsz=36 wght=600
pyftsubset <font> --unicodes=U+0020-007E,U+00A0-00FF,U+2013,U+2014,U+2018,U+2019,U+201C,U+201D,U+2022,U+2026 --layout-features=kern,liga,calt
```
