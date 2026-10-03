"""Reconstruct the existing archived base, then apply the editable source overlay."""
from pathlib import Path
import base64,io,shutil,zipfile
root=Path(__file__).resolve().parents[1]
parts=root/'buildsrc671c'
encoded=''.join((parts/f'src.b64.part{i:02}').read_text()[:9000] if i in (0,2) else (parts/f'src.b64.part{i:02}').read_text() for i in range(10))
android=root/'android'
android.mkdir(exist_ok=True)
with zipfile.ZipFile(io.BytesIO(base64.b64decode(encoded))) as z:
    for item in z.infolist():
        target=(android/item.filename).resolve()
        if not target.is_relative_to(android.resolve()): raise ValueError('Unsafe archive path')
    z.extractall(android)
shutil.copytree(root/'overrides',android,dirs_exist_ok=True)
shutil.copy2(root/'build.gradle',android/'build.gradle')
shutil.copy2(root/'settings.gradle',android/'settings.gradle')
# Remove legacy raster launcher that otherwise takes precedence over the new vector.
(android/'app/src/main/res/drawable/farescout_icon.png').unlink(missing_ok=True)
print('Prepared Android source at',android)
