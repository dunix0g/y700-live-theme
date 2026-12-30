// Exact 4x4 Bayer ordered dithering matrix (Bayer, 1973).

int bayer4x4Index(ivec2 p) {
  int x = p.x & 3;
  int y = p.y & 3;
  int idx = y * 4 + x;
  // Standard 4x4 Bayer threshold order:
  //  0  8  2 10
  // 12  4 14  6
  //  3 11  1  9
  // 15  7 13  5
  const int B[16] = int[16](
     0,  8,  2, 10,
    12,  4, 14,  6,
     3, 11,  1,  9,
    15,  7, 13,  5
  );
  return B[idx];
}

float bayer4x4(ivec2 p) {
  return (float(bayer4x4Index(p)) + 0.5) / 16.0;
}
