package cn.edu.hdu.photostudio.controller;

import cn.edu.hdu.photostudio.mapper.OrderMapper;
import cn.edu.hdu.photostudio.mapper.PhotoMapper;
import cn.edu.hdu.photostudio.mapper.PhotoVersionMapper;
import cn.edu.hdu.photostudio.mapper.DeliveryMapper;
import cn.edu.hdu.photostudio.mapper.ReviewMapper;
import cn.edu.hdu.photostudio.pojo.CustomerAcceptance;
import cn.edu.hdu.photostudio.pojo.Order;
import cn.edu.hdu.photostudio.pojo.Photo;
import cn.edu.hdu.photostudio.pojo.PhotoVersion;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.service.Support;
import cn.edu.hdu.photostudio.util.Roles;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 照片版本上传与下载、在线预览
 * 对应原 Flask 的 upload_photo / upload_batch / raw_download / raw_download_all / final_download / preview
 */
@Controller
public class PhotoController {

    private static final Set<String> ALLOWED = Set.of("jpg", "jpeg", "png", "webp", "tif", "tiff",
            "raw", "dng", "cr2", "nef", "arw");

    private final Support support;
    private final OrderMapper orderMapper;
    private final PhotoMapper photoMapper;
    private final PhotoVersionMapper versionMapper;
    private final ReviewMapper reviewMapper;
    private final DeliveryMapper deliveryMapper;

    @Value("${studio.upload-dir:./uploads}")
    private String uploadDir;

    public PhotoController(Support support, OrderMapper orderMapper, PhotoMapper photoMapper,
                           PhotoVersionMapper versionMapper, ReviewMapper reviewMapper,
                           DeliveryMapper deliveryMapper) {
        this.support = support;
        this.orderMapper = orderMapper;
        this.photoMapper = photoMapper;
        this.versionMapper = versionMapper;
        this.reviewMapper = reviewMapper;
        this.deliveryMapper = deliveryMapper;
    }

    // ------------------------------------------------------------------ 单张上传

    @PostMapping("/orders/{oid}/upload")
    @Roles({"photographer", "retoucher", "admin"})
    public String upload(@PathVariable Integer oid,
                         @RequestParam(defaultValue = "") String code,
                         @RequestParam(defaultValue = "sample") String kind,
                         @RequestParam(required = false) String source_version_id,
                         @RequestParam("file") MultipartFile file,
                         HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }
        if (!"active".equals(o.getAppointmentStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        String ext = extension(file.getOriginalFilename());
        if (!ALLOWED.contains(ext)) {
            SessionUtil.flash(session, "danger", "不支持的文件格式。");
            return "redirect:/orders/" + oid;
        }
        if (!List.of("original", "sample", "retouch", "revision").contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if ("photographer".equals(u.getRole()) && !List.of("original", "sample").contains(kind)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if ("retoucher".equals(u.getRole()) && !List.of("retouch", "revision").contains(kind)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        String photoCode = code == null || code.isBlank()
                ? "IMG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase()
                : code.trim();

        Photo photo = photoMapper.findLiveByOrderAndCode(o.getId(), photoCode);
        if (photo == null && List.of("retouch", "revision").contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String digest = sha256(data);

        try {
            if (photo == null) {
                photo = new Photo();
                photo.setOrderId(o.getId());
                photo.setCode(photoCode);
                photo.setCreatedAt(LocalDateTime.now());
                photoMapper.insert(photo);
            }

            Integer sourceId = null;
            if ("revision".equals(kind)) {
                try {
                    sourceId = Integer.valueOf(source_version_id);
                } catch (Exception ex) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
                PhotoVersion src = versionMapper.findById(sourceId);
                if (src == null || !src.getPhotoId().equals(photo.getId())
                        || !List.of("retouch", "revision").contains(src.getKind())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
            }

            int vno = versionMapper.maxVersionNo(photo.getId()) + 1;
            Path folder = Paths.get(uploadDir, String.valueOf(o.getId())).toAbsolutePath();
            Files.createDirectories(folder);
            String name = photo.getId() + "_" + vno + "_" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
            Path path = folder.resolve(name);
            Files.write(path, data);

            PhotoVersion ver = new PhotoVersion();
            ver.setPhotoId(photo.getId());
            ver.setVersionNo(vno);
            ver.setKind(kind);
            ver.setFilePath(path.toString());
            ver.setSha256(digest);
            ver.setUploadedBy(u.getId());
            ver.setSourceVersionId(sourceId);
            ver.setCreatedAt(LocalDateTime.now());
            versionMapper.insert(ver);

            if (List.of("retouch", "revision").contains(kind)) {
                CustomerAcceptance a = reviewMapper.findAcceptance(o.getId());
                if (a != null) {
                    reviewMapper.updateAcceptance(o.getId(), "pending", null, null);
                }
            }
            if ("original".equals(kind) && photo.getOriginalPath() == null) {
                photoMapper.updateOriginal(photo.getId(), path.toString(), digest);
            }
            if ("sample".equals(kind)) {
                orderMapper.updateStage(o.getId(), "样片已发布");
            }
            support.log(u, o, "照片版本上传", photoCode + " V" + vno + " " + kind + " SHA256:" + digest);
            SessionUtil.flash(session, "success", "上传成功：" + photoCode + " V" + vno);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 批量上传

    @PostMapping("/orders/{oid}/upload-batch")
    @Roles({"photographer", "retoucher", "admin"})
    public String uploadBatch(@PathVariable Integer oid,
                              @RequestParam(defaultValue = "sample") String kind,
                              @RequestParam("files") List<MultipartFile> files,
                              HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }
        if (!List.of("original", "sample", "retouch").contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if ("photographer".equals(u.getRole()) && !List.of("original", "sample").contains(kind)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if ("retoucher".equals(u.getRole()) && !"retouch".equals(kind)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        List<MultipartFile> real = new ArrayList<>();
        for (MultipartFile f : files) {
            if (f != null && !f.isEmpty()) {
                real.add(f);
            }
        }
        if (real.isEmpty()) {
            SessionUtil.flash(session, "warning", "请至少选择一张照片。");
            return "redirect:/orders/" + oid;
        }

        List<String> success = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (MultipartFile f : real) {
            String ext = extension(f.getOriginalFilename());
            if (!ALLOWED.contains(ext)) {
                failed.add(f.getOriginalFilename() + "（格式不支持）");
                continue;
            }
            try {
                byte[] data = f.getBytes();
                String digest = sha256(data);
                String stem = f.getOriginalFilename() == null ? "PHOTO"
                        : f.getOriginalFilename().split("\\.")[0].replaceAll("[^A-Za-z0-9_\\-]", "");
                if (stem.isEmpty()) {
                    stem = "PHOTO";
                }
                if (stem.length() > 24) {
                    stem = stem.substring(0, 24);
                }
                String photoCode = stem.toUpperCase() + "-"
                        + UUID.randomUUID().toString().replace("-", "").substring(0, 5).toUpperCase();

                Photo photo = photoMapper.findLiveByOrderAndCode(o.getId(), photoCode);
                if (photo == null) {
                    photo = new Photo();
                    photo.setOrderId(o.getId());
                    photo.setCode(photoCode);
                    photo.setCreatedAt(LocalDateTime.now());
                    photoMapper.insert(photo);
                }
                int vno = versionMapper.maxVersionNo(photo.getId()) + 1;
                Path folder = Paths.get(uploadDir, String.valueOf(o.getId())).toAbsolutePath();
                Files.createDirectories(folder);
                String name = photo.getId() + "_" + vno + "_" + UUID.randomUUID().toString().replace("-", "")
                        + "." + ext;
                Path path = folder.resolve(name);
                Files.write(path, data);

                PhotoVersion ver = new PhotoVersion();
                ver.setPhotoId(photo.getId());
                ver.setVersionNo(vno);
                ver.setKind(kind);
                ver.setFilePath(path.toString());
                ver.setSha256(digest);
                ver.setUploadedBy(u.getId());
                ver.setCreatedAt(LocalDateTime.now());
                versionMapper.insert(ver);

                if ("original".equals(kind) && photo.getOriginalPath() == null) {
                    photoMapper.updateOriginal(photo.getId(), path.toString(), digest);
                }
                if ("sample".equals(kind)) {
                    orderMapper.updateStage(o.getId(), "样片已发布");
                }
                support.log(u, o, "批量照片上传", photoCode + " V" + vno + " " + kind + " SHA256:" + digest);
                success.add(f.getOriginalFilename());
            } catch (Exception ex) {
                failed.add(f.getOriginalFilename() + "（上传失败）");
            }
        }

        SessionUtil.flash(session, failed.isEmpty() ? "success" : "warning",
                "批量上传完成：成功 " + success.size() + " 张，失败 " + failed.size() + " 张。");
        if (!failed.isEmpty()) {
            SessionUtil.flash(session, "danger", "失败文件：" + String.join("；", failed));
        }
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 下载

    @GetMapping("/orders/{oid}/raw/{vid}")
    @Roles({"customer"})
    public ResponseEntity<Resource> rawDownload(@PathVariable Integer oid, @PathVariable Integer vid,
                                                HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        requireAlbum(session, o);
        if (!support.paid(o, 2)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        PhotoVersion v = versionMapper.findById(vid);
        if (v == null || !"original".equals(v.getKind())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Photo p = photoMapper.findById(v.getPhotoId());
        if (p == null || !p.getOrderId().equals(o.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return fileAttachment(Paths.get(v.getFilePath()));
    }

    @GetMapping("/orders/{oid}/raw-download-all")
    @Roles({"customer"})
    public ResponseEntity<Resource> rawDownloadAll(@PathVariable Integer oid, HttpSession session) throws IOException {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        requireAlbum(session, o);
        if (!support.paid(o, 2)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        List<PhotoVersion> versions = versionMapper.listByOrder(o.getId());
        List<PhotoVersion> existing = new ArrayList<>();
        for (PhotoVersion v : versions) {
            if ("original".equals(v.getKind()) && Files.isRegularFile(Paths.get(v.getFilePath()))) {
                existing.add(v);
            }
        }
        if (existing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (ZipOutputStream zf = new ZipOutputStream(buf, StandardCharsets.UTF_8)) {
            for (PhotoVersion v : existing) {
                Photo p = photoMapper.findById(v.getPhotoId());
                String path = v.getFilePath();
                String ext = path.contains(".") ? path.substring(path.lastIndexOf('.')) : "";
                ZipEntry entry = new ZipEntry(p.getCode() + "_V" + v.getVersionNo() + ext);
                zf.putNextEntry(entry);
                zf.write(Files.readAllBytes(Paths.get(path)));
                zf.closeEntry();
            }
        }
        String filename = o.getCode() + "_全部原片.zip";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(buf.toByteArray()));
    }

    @GetMapping("/orders/{oid}/download/{vid}")
    @Roles({"customer"})
    public ResponseEntity<Resource> finalDownload(@PathVariable Integer oid, @PathVariable Integer vid,
                                                  HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (!support.paid(o, 3)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (deliveryMapper.countVersionInConfirmedBatch(o.getId(), vid) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        PhotoVersion v = versionMapper.findById(vid);
        if (v == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return fileAttachment(Paths.get(v.getFilePath()));
    }

    @GetMapping("/orders/{oid}/preview/{vid}")
    public ResponseEntity<Resource> preview(@PathVariable Integer oid, @PathVariable Integer vid,
                                            HttpSession session) throws IOException {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);

        if ("customer".equals(u.getRole()) && !support.paid(o, 2)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (Boolean.TRUE.equals(o.getClosed())) {
            if (!deliveryMapper.listDeliveredVersionIds(o.getId()).contains(vid)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } else {
            requireAlbum(session, o);
        }

        PhotoVersion v = versionMapper.findById(vid);
        if (v == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Photo p = photoMapper.findById(v.getPhotoId());
        if (p == null || !p.getOrderId().equals(o.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Path path = Paths.get(v.getFilePath());
        if (!Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String contentType = Files.probeContentType(path);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(contentType == null ? MediaType.APPLICATION_OCTET_STREAM
                        : MediaType.parseMediaType(contentType))
                .body(new FileSystemResource(path));
    }

    // ------------------------------------------------------------------ 工具方法

    private void requireAlbum(HttpSession session, Order o) {
        User u = support.me(session);
        if ("customer".equals(u.getRole()) && !SessionUtil.albumUnlocked(session, o.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private ResponseEntity<Resource> fileAttachment(Path path) {
        if (!Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(path.getFileName().toString(), StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new FileSystemResource(path));
    }

    private String extension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
    }

    private String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
