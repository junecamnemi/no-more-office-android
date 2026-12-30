"""플레이스토어용 AAB. nmo_android 는 읽기만 한다.
python build_play.py  -> out/NoMoreOffice-<버전>-play.aab (업로드 키 서명), 비밀번호는 출력하지 않는다."""
import hashlib, os, re, secrets, shutil, struct, subprocess, sys, zipfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path("D:/qa/nmo_play")
SRC = Path("D:/qa/nmo_android")
KEYS = Path("D:/Hermes/_keys/nmo-play")
JDK = Path("D:/Dev/jdk17/bin")
APP = "com.camnemi.nomoreoffice"
OLD = "kr.nmo.documents"
REPO = "https://github.com/junecamnemi/no-more-office-android"


def key():
    ks, pf = KEYS / "upload.jks", KEYS / "key.properties"
    if ks.exists():
        return
    KEYS.mkdir(parents=True, exist_ok=True)
    pw = secrets.token_urlsafe(24)
    pf.write_text(f"storePassword={pw}\nkeyPassword={pw}\nkeyAlias=upload\nstoreFile={ks.as_posix()}\n", encoding="utf-8")
    env = dict(os.environ, NMO_PW=pw)
    subprocess.run([str(JDK / "keytool.exe"), "-genkeypair", "-keystore", str(ks), "-storetype", "PKCS12", "-alias", "upload",
                    "-keyalg", "RSA", "-keysize", "4096", "-validity", "10950", "-dname", "CN=No More Office, O=CAMNEMI, C=KR",
                    "-storepass:env", "NMO_PW", "-keypass:env", "NMO_PW"], check=True, env=env, capture_output=True)
    print("업로드 키 만듦", ks)


def edit(p, *pairs):
    s = p.read_text(encoding="utf-8")
    for a, b in pairs:
        assert a in s, (p.name, a)
        s = s.replace(a, b)
    p.write_text(s, encoding="utf-8", newline="\n")


def snapshot():
    a = HERE / "android"
    for d in ("src", "generated"):
        subprocess.run(["robocopy", str(SRC / "android" / d), str(a / d), "/MIR", "/NFL", "/NDL", "/NJH", "/NJS", "/NP"], check=False)
    for f in ("build.gradle", "gradle.properties", "settings.gradle"):
        shutil.copyfile(SRC / "android" / f, a / f)
    s = (a / "build.gradle").read_text(encoding="utf-8").replace("'../eo/", f"'{SRC.as_posix()}/eo/")
    s = s.replace(f"applicationId '{OLD}'", f"applicationId '{APP}'")
    assert APP in s
    s = re.sub(r"    signingConfigs\.debug \{.*?\n    \}", f"""    def kp = new Properties()
    file('{KEYS.as_posix()}/key.properties').withInputStream {{ kp.load(it) }}
    signingConfigs {{ upload {{
        storeFile file(kp.storeFile)
        storePassword kp.storePassword
        keyAlias kp.keyAlias
        keyPassword kp.keyPassword
    }} }}
    buildTypes.release {{ signingConfig signingConfigs.upload; minifyEnabled false; debuggable false }}""", s.replace("\r\n", "\n"), flags=re.S)
    assert "signingConfigs.upload" in s
    (a / "build.gradle").write_text(s, encoding="utf-8", newline="\n")
    edit(a / "src/main/AndroidManifest.xml", (OLD + ".asc.provider", APP + ".asc.provider"))
    edit(a / "gradle.properties", ("-Xmx4608m", "-Xmx3072m"))
    # AGPL: 앱 안에서 소스 주소를 알리고, 링크를 누를 수 있게 한다. <style> 은 Html.fromHtml 이 글자로 보여 주므로 뺀다
    h = a / "generated/assets/editors-licenses.html"
    t = re.sub(r"<style>.*?</style>", "", h.read_text(encoding="utf-8"), flags=re.S)
    assert t.count("<h3>Document editors</h3>") == 1
    t = t.replace("<h3>Document editors</h3>", f'<h3>소스 코드 / Source code</h3>\n<p>No More Office: <a href="{REPO}">{REPO}</a> (AGPL-3.0)</p>\n<h3>Document editors</h3>')
    h.write_text(t, encoding="utf-8", newline="\n")
    edit(a / "src/main/kotlin/kr/nmo/Settings.kt", ("it.readText()},0)}", "it.readText()},0);movementMethod=android.text.method.LinkMovementMethod.getInstance()}"))
    left = [str(p) for p in (a / "src").rglob("*") if p.suffix in (".kt", ".xml") and OLD in p.read_text(encoding="utf-8")]
    assert not left, left


def gradle():
    # 환경은 nmo_android 와 같고(오프라인 캐시 공용), 프로젝트만 이 폴더다
    ps = f""". {SRC.as_posix()}/env.ps1
$r='{SRC.as_posix()}'; $env:GRADLE_USER_HOME="$r/.gradle-home"; $env:HOME="$r/home"; $env:USERPROFILE=$env:HOME
$env:GRADLE_OPTS="-Dorg.gradle.internal.instrumentation.agent=false"; $ErrorActionPreference="Continue"
$g=(Get-ChildItem C:/Users/PC1/.gradle/wrapper/dists/gradle-9.3.1-all -Recurse -Filter gradle.bat | Select-Object -First 1).FullName
& $g -p {HERE.as_posix()}/android -PwithNativeCore=true -PbundleOnly bundleRelease -x lintVitalRelease --offline --no-daemon --console=plain --max-workers=4
exit $LASTEXITCODE"""
    f = HERE / "gradle_play.ps1"
    f.write_text(ps, encoding="utf-8-sig")
    log = HERE / "gradle.log"
    with open(log, "wb") as h:
        rc = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(f)], stdout=h, stderr=subprocess.STDOUT).returncode
    if rc:
        print(log.read_text(encoding="utf-8", errors="replace")[-3500:])
        sys.exit(rc)


def check():
    aab = next((HERE / "android/build/outputs/bundle/release").glob("*.aab"))
    ver = re.search(r'versionName "([^"]+)"', (HERE / "android/build.gradle").read_text(encoding="utf-8")).group(1)
    code = re.search(r"versionCode (\d+)", (HERE / "android/build.gradle").read_text(encoding="utf-8")).group(1)
    out = HERE / "out" / f"NoMoreOffice-{ver}-{code}-play.aab"
    out.parent.mkdir(exist_ok=True)
    shutil.copyfile(aab, out)
    r = subprocess.run([str(JDK / "jarsigner.exe"), "-J-Duser.language=en", "-verify", str(out)], capture_output=True, text=True, errors="replace")
    print("서명", "OK" if "jar verified" in r.stdout else r.stdout[-500:])
    c = subprocess.run([str(JDK / "keytool.exe"), "-J-Duser.language=en", "-printcert", "-jarfile", str(out)], capture_output=True, text=True, errors="replace").stdout
    print("\n".join(x.strip() for x in c.splitlines() if re.search("Owner|SHA1:|SHA256:|until", x)))
    with zipfile.ZipFile(out) as z:
        m = z.read("base/manifest/AndroidManifest.xml")
        for w in (APP, OLD, "android.permission.INTERNET", "debuggable", "asc.provider"):
            print("매니페스트", w, w.encode() in m)
        print("권한", sorted(set(re.findall(rb"[\w.]+\.permission\.[\w.]+", m))))
        n = bad = 0
        for i in z.namelist():
            if i.endswith(".so"):
                b = z.read(i); n += 1
                base = struct.unpack_from("<Q", b, 32)[0]; st, k = struct.unpack_from("<HH", b, 54)
                if min(struct.unpack_from("<Q", b, x + 48)[0] for x in range(base, base + st * k, st) if struct.unpack_from("<I", b, x)[0] == 1) < 16384:
                    bad += 1
        print("ELF", n, "16KB 미달", bad)
    print(out.as_posix(), f"{out.stat().st_size:,}", hashlib.sha256(out.read_bytes()).hexdigest())


if __name__ == "__main__":
    (HERE / "android").mkdir(parents=True, exist_ok=True)
    key(); snapshot(); gradle(); check()
