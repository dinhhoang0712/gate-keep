export const MAX_IMAGE_BYTES = 8 * 1024 * 1024;
const IMAGE_TYPES = ['image/png', 'image/jpeg'];

/** Camera frames of the same code are one scan; a different code or a 3 s pause starts a new one. */
export function shouldSubmitFrame(last, value, now, windowMs = 3000) {
  return !(last && last.value === value && now - last.at < windowMs);
}

export function validateImageFile(file) {
  if (!file) return 'Chưa chọn ảnh.';
  if (!IMAGE_TYPES.includes(file.type)) return 'Chỉ nhận ảnh PNG hoặc JPEG.';
  if (file.size > MAX_IMAGE_BYTES) return 'Ảnh quá lớn (tối đa 8 MB).';
  return '';
}
