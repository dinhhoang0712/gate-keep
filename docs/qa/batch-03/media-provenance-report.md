# Media provenance report — BATCH-03 Standard Dataset v2.0

Written for: Technical Lead / Project Owner (acceptance review). Generated from `evidence/dataset/asset-manifest.json`; no source attribution was invented.

## 1. Inventory (60 banner assets, none procedural, none stock photography)

| Generation tool (as evidenced) | Count | Evidence for the attribution |
|---|---|---|
| Google Gemini | 30 | source file name contains the tool name |
| ChatGPT image generation | 20 | source file name contains the tool name |
| **Unknown / not recorded** | 10 | title-style download names (SD2-EVT-018 … SD2-EVT-027); the tool is NOT recorded anywhere and stays UNKNOWN until the Project Owner confirms |

## 2. Separate fields (not to be merged)

- `generationTool` — what the repository can prove (above). Unknown stays unknown.
- `permissionConfirmation` — **CONFIRMED_BY_PROJECT_OWNER for all 60** (confirmed by the Project Owner in the BATCH-03 finalization session; no timestamp or signature recorded). Tool attribution is unchanged: 30 Gemini, 20 ChatGPT, 10 unknown.
- `attribution` — none required by the evidence available; to be revisited if the Project Owner finds a tool requiring it.

## 3. Known limits (explicit)

- The raw source images (`assets/incoming/*.png`) are no longer in the working tree (removed after ingestion, not by this agent); `sourceSha256` is therefore UNAVAILABLE for every asset and the exact prompt/session per image is not proven (intended scene prompts are in `image-prompts.tsv`).
- The curated 1600×900 JPEG banners are what is tracked/available to teammates and what was ingested.
- Reproducibility check: 60/60 banner files in `docs/design/batch-03/standard-dataset-v2/assets/banners/` match the manifest `sha256`; missing 0; mismatching 0.
- No additional image was generated and the dataset was not reseeded to change attribution.

## 4. Stored objects

Each asset is stored as a normalised JPEG banner and thumbnail in the private bucket `ticketing-public-media` (key, size and SHA-256 per asset are in the manifest). `seed-standard-ticketing-dataset.ps1 -Mode validate` re-verifies 60 READY banners, 60 thumbnails and 60 distinct checksums against the live object store.

## 5. Per-asset table

| Seed key | Event | Tool | Source file name | Permission |
|---|---|---|---|---|
| PRE-EVT-001 | Đêm nhạc Hà Nội Live 2027 | ChatGPT | Ảnh ChatGPT 01_09_12 11 thg 12, 2026-1.png | CONFIRMED_BY_PROJECT_OWNER |
| PRE-EVT-002 | Techconnect Summit 2027 | ChatGPT | Ảnh ChatGPT 01_09_13 11 thg 12, 2026-2.png | CONFIRMED_BY_PROJECT_OWNER |
| PRE-EVT-003 | Giải chạy Peak Sports 2027 | ChatGPT | Ảnh ChatGPT 01_09_15 11 thg 12, 2026-3.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-001 | Hà Nội Acoustic Night – Tiếng đàn mùa đông | ChatGPT | Ảnh ChatGPT 01_09_17 11 thg 12, 2026-4.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-002 | Sài Gòn Jazz Under The Stars | ChatGPT | Ảnh ChatGPT 01_09_20 11 thg 12, 2026-5.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-003 | Lễ hội Âm nhạc Biển Đà Nẵng 2027 | ChatGPT | Ảnh ChatGPT 01_09_43 11 thg 12, 2026-6.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-004 | Đêm Rock Cổ điển – Hoài niệm 90s | ChatGPT | Ảnh ChatGPT 01_09_44 11 thg 12, 2026-7.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-005 | Concert Dân ca Đương đại Nối Nhịp | ChatGPT | Ảnh ChatGPT 01_09_46 11 thg 12, 2026-8.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-006 | Vũ điệu Điện tử Neon Beat | ChatGPT | Ảnh ChatGPT 01_09_47 11 thg 12, 2026-9.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-007 | Hòa nhạc Giao hưởng Chào Xuân 2027 | ChatGPT | Ảnh ChatGPT 01_09_49 11 thg 12, 2026-10.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-008 | Liveshow Mưa Phố Huế | ChatGPT | Ảnh ChatGPT 01_47_49 11 thg 12, 2026-1.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-009 | Đại nhạc hội Mùa Hè Rực Rỡ | ChatGPT | Ảnh ChatGPT 01_47_51 11 thg 12, 2026-2.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-010 | Đêm nhạc Indie Gác Xép | ChatGPT | Ảnh ChatGPT 01_47_52 11 thg 12, 2026-3.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-011 | Lễ hội Âm nhạc Thu Hà Nội 2026 | ChatGPT | Ảnh ChatGPT 01_47_54 11 thg 12, 2026-4.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-012 | Đêm nhạc Trịnh Công Sơn – Biển Nhớ | ChatGPT | Ảnh ChatGPT 01_47_55 11 thg 12, 2026-5.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-013 | Rap Việt Cypher Sài Gòn 2026 | ChatGPT | Ảnh ChatGPT 01_47_57 11 thg 12, 2026-6.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-014 | Đại hội Âm nhạc Gió Đồng Quê | ChatGPT | Ảnh ChatGPT 01_47_59 11 thg 12, 2026-7.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-015 | Giải chạy Hồ Tây Marathon 2027 | ChatGPT | Ảnh ChatGPT 01_48_01 11 thg 12, 2026-8.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-016 | Giải Bóng rổ Sinh viên Thủ đô 3x3 | ChatGPT | Ảnh ChatGPT 01_48_03 11 thg 12, 2026-9.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-017 | Giải Cầu lông Phong trào TP. Hồ Chí Minh Mở rộng | ChatGPT | Ảnh ChatGPT 01_48_04 11 thg 12, 2026-10.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-018 | Đạp xe Vòng quanh Vịnh Hạ Long | UNKNOWN | Đoàn xe đạp ven vịnh Hạ Long-1.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-019 | Giải Bóng chuyền Bãi biển Đà Nẵng | UNKNOWN | Cú đập bóng bãi biển sôi động-3.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-020 | Ngày hội Pickleball Cần Thơ | UNKNOWN | Sôi động bên sân pickleball ven sông-5.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-021 | Giải Chạy Đêm Phú Mỹ Hưng 2026 | UNKNOWN | Giải chạy đêm bên bờ sông rực rỡ-8.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-022 | Giải Cờ vua Trẻ Toàn quốc 2026 | UNKNOWN | Giải cờ vua thiếu nhi trong đại sảnh-9.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-023 | Giải Leo núi Fansipan Challenge | UNKNOWN | Bình minh trên đường núi phiêu lưu-10.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-024 | Hội thảo Chuyển đổi số Doanh nghiệp SME 2027 | UNKNOWN | Biểu ngữ hội nghị công nghệ tương lai-5.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-025 | Workshop Thiết kế Trải nghiệm Người dùng cho người mới | UNKNOWN | Xưởng sáng tạo thiết kế UX hiện đại-2.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-026 | Diễn đàn Trí tuệ nhân tạo Ứng dụng trong Giáo dục | UNKNOWN | Hội nghị giáo dục công nghệ tương lai-3.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-027 | Hội nghị An toàn Thông tin Sinh viên | UNKNOWN | Hội nghị công nghệ an ninh mạng hiện đại-4.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-028 | Workshop Khởi nghiệp Tinh gọn cùng Mentor | Gemini | Gemini_Generated_Image_v1dd09v1dd09v1dd.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-029 | Tọa đàm Kinh tế Tuần hoàn Việt Nam | Gemini | Gemini_Generated_Image_v1dd09v1dd09v1dd (1).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-030 | Hội thảo Dữ liệu lớn trong Y tế | Gemini | Gemini_Generated_Image_v1dd09v1dd09v1dd (2).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-031 | Workshop Kỹ năng Thuyết trình Chuyên nghiệp | Gemini | Gemini_Generated_Image_v1dd09v1dd09v1dd (3).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-032 | Hội thảo Fintech Việt Nam 2026 | Gemini | Gemini_Generated_Image_v1dd09v1dd09v1dd (4).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-033 | Workshop Nhiếp ảnh Phố cho Người mới | Gemini | Gemini_Generated_Image_irir22irir22irir.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-034 | Hội thảo Logistics Thông minh miền Trung | Gemini | Gemini_Generated_Image_v1dd09v1dd09v1dd (5).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-035 | Triển lãm Tranh Sơn mài Đương đại | Gemini | Gemini_Generated_Image_irir22irir22irir (1).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-036 | Đêm Kịch nói Hà Nội Xưa | Gemini | Gemini_Generated_Image_irir22irir22irir (2).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-037 | Festival Múa rối nước Thăng Long | Gemini | Gemini_Generated_Image_irir22irir22irir (3).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-038 | Triển lãm Nhiếp ảnh Di sản Miền Trung | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw.png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-039 | Liên hoan Phim Ngắn Sinh viên 2027 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (1).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-040 | Triển lãm Gốm Bát Tràng Sáng tạo | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (2).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-041 | Triển lãm Điêu khắc Ánh sáng 2026 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (3).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-042 | Đêm Cải lương Truyền thống | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (4).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-043 | Ngày hội Tình nguyện Mùa Đông Ấm | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (5).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-044 | Chợ Phiên Xanh – Hàng Việt Bền vững | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (6).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-045 | Ngày hội Hiến máu Nhân đạo 2027 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (7).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-046 | Dọn Bờ Sông – Ngày Môi trường Cộng đồng | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (8).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-047 | Lễ hội Ẩm thực Đường phố Sinh viên | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (9).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-048 | Ngày hội Gia đình Sống xanh | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (10).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-049 | Chương trình Mùa Hè Xanh Chuẩn bị | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (12).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-050 | Ngày hội Chào Tân Sinh viên 2026 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (11).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-051 | Chợ Quê Cuối Tuần – Tháng 10 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (13).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-052 | Hội chợ Sách Cũ Cộng đồng 2026 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (14).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-053 | Hội chợ Triển lãm Thương hiệu Địa phương 2027 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (15).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-054 | Cuộc thi Đố vui Kiến thức Tổng hợp Đại chúng | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (16).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-055 | Ngày hội Thú cưng Sài Gòn 2026 | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (17).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-056 | Lễ kỷ niệm Thành lập Câu lạc bộ Sưu tầm | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (18).png | CONFIRMED_BY_PROJECT_OWNER |
| SD2-EVT-057 | Đêm Gala Gây quỹ Từ thiện | Gemini | Gemini_Generated_Image_lyywwtlyywwtlyyw (19).png | CONFIRMED_BY_PROJECT_OWNER |
