/** Trả về YYYY-MM-DD theo GIỜ ĐỊA PHƯƠNG (toISOString() trả ngày UTC nên sai trước 7h sáng ở VN). */
export function toLocalDateString(d: Date = new Date()): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}
