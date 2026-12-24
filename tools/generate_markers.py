"""Regenerates app/src/main/assets/markers/marker_00..23.png (ArUco DICT_4X4_50 with a white quiet zone).
Usage: pip install opencv-contrib-python-headless numpy ; python tools/generate_markers.py"""
import cv2, os
d = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50)
out = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'markers')
os.makedirs(out, exist_ok=True)
for i in range(24):
    img = cv2.aruco.generateImageMarker(d, i, 600)
    cv2.imwrite(os.path.join(out, f'marker_{i:02d}.png'), cv2.copyMakeBorder(img, 100, 100, 100, 100, cv2.BORDER_CONSTANT, value=255))
