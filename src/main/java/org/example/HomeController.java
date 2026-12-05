package org.example;

import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

@Controller
public class HomeController {

    private static final Logger logger = Logger.getLogger(HomeController.class.getName());

    @Autowired private HistorialService historialService;

    @GetMapping("/")
    public String inicio(HttpSession session) {
        limpiarSesion(session);
        return "index";
    }

    @PostMapping("/iniciar-relevamiento")
    public String iniciarRelevamiento(
            @RequestParam("nombreRelevamiento") String nombre,
            @RequestParam(value = "modoOficinas", required = false) String modoOficinas,
            @RequestParam(value = "archivo", required = false) MultipartFile archivo,
            Model model,
            HttpSession session
    ) {
        try {
            if (nombre == null || nombre.trim().isEmpty()) {
                model.addAttribute("error", "El nombre del relevamiento es obligatorio");
                return "index";
            }

            nombre = nombre.trim();
            session.setAttribute("nombreRelevamiento", nombre);

            List<Oficina> oficinas = new ArrayList<>();
            if ("CON_EXCEL".equals(modoOficinas) && archivo != null && !archivo.isEmpty()) {
                oficinas = ExcelService.leerOficinasDesdeExcel(archivo, nombre);
            }

            RelevamientoOficina rel = new RelevamientoOficina(nombre);
            rel.iniciarConOficinas(nombre, oficinas);
            session.setAttribute("relevamientoOficina", rel);

            try {
                Long id = historialService.crearOficina(rel);
                session.setAttribute("historialOficinaId", id);
                session.setMaxInactiveInterval(604800); // 7 días
                logger.info("Relevamiento oficina iniciado: " + nombre + " con ID: " + id);
            } catch (Exception ex) {
                logger.severe("Error al crear relevamiento en BD: " + ex.getMessage());
                model.addAttribute("error", "Error al inicializar el relevamiento");
                return "index";
            }

            return "redirect:/oficinas/relevamiento";

        } catch (Exception ex) {
            logger.severe("Error en iniciarRelevamiento: " + ex.getMessage());
            model.addAttribute("error", "Error inesperado al iniciar relevamiento");
            return "index";
        }
    }

    @GetMapping("/oficinas/exportar/excel")
    public ResponseEntity<byte[]> exportarExcelOficinas(HttpSession session) {
        try {
            RelevamientoOficina rel = (RelevamientoOficina) session.getAttribute("relevamientoOficina");
            if (rel == null) {
                logger.warning("Intento de exportar oficinas con datos nulos");
                return ResponseEntity.status(404).build();
            }

            byte[] excel = ExportService.generarExcelOficinas(rel);
            if (excel == null) {
                logger.warning("Error generando Excel de oficinas");
                return ResponseEntity.status(500).build();
            }

            String filename = ExportService.generarNombreArchivo(rel.getNombre(), "xlsx");
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(excel);

        } catch (Exception e) {
            logger.severe("Error exportando Excel de oficinas: " + e.getMessage());
            return ResponseEntity.status(500).build();
        }
    }

    private void limpiarSesion(HttpSession session) {
        session.removeAttribute("relevamientoOficina");
        session.removeAttribute("nombreRelevamiento");
        session.removeAttribute("yaGuardado");
        session.removeAttribute("historialOficinaId");
    }
}