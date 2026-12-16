#!/usr/bin/env python3
"""Prepare exact owner-supplied fonts from the original private archive, if present."""
import hashlib
import pathlib
import sys
import zipfile

SPECS = [
    ("ArialMTPro-Medium.otf", "ArialMTPro.otf", "0cd843c4954aebbf319f4af00808aade311848481d769ef7c334901b87bdd570", 54868),
    ("Billionthine Personal Use Only.otf", "Billionthine.otf", "1c9de6d50ddc1ec7709ea51d9d41440947b0aa82e866c59b76066f2efc70beca", 522032),
    ("ITCSymbolStd-Medium.otf", "ITCSymbol.otf", "18315239feef700103adc529f0f13f0ff402ba71a446abe1f9152b32c499357b", 56452),
    ("Lavineta.ttf", "Lavineta.ttf", "4d260078d16eacc60c5bb479d7e6bf91190d5c623a76d58ea5620cc83e25d240", 70956),
    ("LibreCaslonText-Regular.ttf", "LibreCaslonText.ttf", "912cda295d683d283f65944563ef2204413ef85bf49748482a5e263c4d56afd4", 91316),
    ("Splash-Regular.ttf", "Splash.ttf", "5a259d59f42219045637a476482a945dd6a2b8691d7ae7fa1d377b573266dadd", 1471812),
    ("TimesNRMTPro.ttf", "TimesNRMTPro.ttf", "c4f1f568a1065de0b2f051f185fe89ae548387dfef20b8163973f8035d6ee91b", 118180),
    ("soda.ttf", "Soda.ttf", "1b26f3f4ab641201f8ae5f2ff3ff9651a39e299b8ce10e204f735e877b956a4c", 236928),
    ("splashpoint.otf", "Splashpoint.otf", "7ae466359c4a5eca4f7754f5a0c35c5b8d888a74616ad60c036078d64273cf75", 20044),
    ("vodka.ttf", "Vodka.ttf", "8377ba26409cc0d336a423a32af94987e0ae1af2de103c0f86c802e9d09e6569", 183228),
    ("wingding.ttf", "Wingdings.ttf", "d5ee8b3f58fb5a0dd0b37fcc0146c39fa686b746ac0d57f8eeda0c1e9a1cbc59", 88476),
]
archive, dest = map(pathlib.Path, sys.argv[1:])
if not archive.exists():
    print("Personal Fonts.zip not supplied; using the two existing OFL assets.")
    sys.exit(0)
# Validate every expected member before writing any output. Never extract paths from the archive.
if archive.stat().st_size > 16 * 1024 * 1024:
    raise ValueError("Personal font archive too large")
validated = []
with zipfile.ZipFile(archive) as z:
    if len(z.infolist()) > 64:
        raise ValueError("Too many archive entries")
    for name, filename, expected, size in SPECS:
        matches = [i for i in z.infolist() if i.filename == name]
        if len(matches) != 1 or matches[0].file_size != size:
            raise ValueError("Unexpected font member: " + name)
        with z.open(matches[0]) as stream:
            data = stream.read(size + 1)
        if len(data) != size or hashlib.sha256(data).hexdigest() != expected:
            raise ValueError("Font hash mismatch: " + name)
        validated.append((filename, data))
dest.mkdir(parents=True, exist_ok=True)
for filename, data in validated:
    (dest / filename).write_bytes(data)
print("Verified and prepared all 11 original personal fonts.")
