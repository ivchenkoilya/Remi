"""Fetch the two pinned models at build time and synthesize the seven REMI cues."""
from pathlib import Path
import math, wave, hashlib, struct, urllib.request, shutil

main = Path(__file__).resolve().parents[1] / 'app/src/main'
assets = main / 'assets'
assets.mkdir(exist_ok=True)
for lang, name, sha in [
    ('ru','ru-0.22','961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4'),
    ('en','en-us-0.15','30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498')
]:
    target = assets / (lang + '.zip')
    if not target.exists():
        url = 'https://alphacephei.com/vosk/models/vosk-model-small-' + name + '.zip'
        with urllib.request.urlopen(url,timeout=120) as src, target.open('wb') as out:
            shutil.copyfileobj(src,out)
    if hashlib.sha256(target.read_bytes()).hexdigest() != sha:
        target.unlink()
        raise ValueError('Model checksum mismatch: ' + lang)
raw = main / 'res/raw'
raw.mkdir(exist_ok=True)
for name, notes, gap in [
    ('wake',[587,880],.075),('start',[740],.04),('stop',[740,554],.04),
    ('saved',[659,988,1175],.065),('error',[440,370],.1),
    ('alert',[587,880,1175,988,740,880],.26),('finish',[494,740,988],.09)
]:
    rate = 24000
    long = name == 'alert'
    with wave.open(str(raw / (name+'.wav')),'w') as w:
        w.setparams((1,2,rate,0,'NONE',''))
        sound = bytearray()
        for i in range(int(rate*(gap*len(notes)+(1.2 if long else .27)))):
            v = 0
            for j,hz in enumerate(notes):
                t = i/rate - j*gap
                if t < 0: continue
                a = math.tau*t*hz
                v += (math.sin(a)+.21*math.sin(2.003*a)+.06*math.sin(3*a))*min(1,t/.016)*math.exp(-t*(4.6 if long else 19))
            sound.extend(struct.pack('<h', int(v*(15500 if long else 9000))))
        w.writeframes(sound)
