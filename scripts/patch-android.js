// Añade permisos de ubicación y mantiene la pantalla activa en el manifiesto de Android.
const fs = require("fs");
const f = "android/app/src/main/AndroidManifest.xml";
let m = fs.readFileSync(f, "utf8");
const perms = [
  "android.permission.ACCESS_FINE_LOCATION",
  "android.permission.ACCESS_COARSE_LOCATION",
  "android.permission.WAKE_LOCK",
];
let add = "";
for (const p of perms) if (!m.includes(p)) add += `    <uses-permission android:name="${p}" />\n`;
if (!m.includes("android.hardware.location.gps"))
  add += `    <uses-feature android:name="android.hardware.location.gps" android:required="false" />\n`;
m = m.replace("</manifest>", add + "</manifest>");
fs.writeFileSync(f, m);
console.log("Manifiesto actualizado");

// Copia los íconos de la app (resources/android) sobre los de plantilla.
const path = require("path");
function copyDir(from, to){
  for (const e of fs.readdirSync(from, { withFileTypes:true })){
    const s = path.join(from, e.name), d = path.join(to, e.name);
    if (e.isDirectory()){ fs.mkdirSync(d, { recursive:true }); copyDir(s, d); }
    else fs.copyFileSync(s, d);
  }
}
copyDir("resources/android", "android/app/src/main/res");
console.log("Íconos actualizados");
