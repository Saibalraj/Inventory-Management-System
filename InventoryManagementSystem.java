import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.DecimalFormat;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.*;

public class InventoryManagementSystem extends JFrame {
    // File to persist inventory
    private static final Path INVENTORY_CSV = Paths.get("inventory.csv");

    // Table columns
    private static final String[] COLUMNS = {"SKU", "Name", "Category", "Quantity", "Unit Price", "Total Value", "Last Updated"};

    // In-memory model
    private final DefaultTableModel tableModel;
    private final JTable table;

    // Input fields
    private final JTextField skuField = new JTextField(10);
    private final JTextField nameField = new JTextField(14);
    private final JTextField categoryField = new JTextField(10);
    private final JTextField quantityField = new JTextField(6);
    private final JTextField priceField = new JTextField(8);

    // Search & status
    private final JTextField searchField = new JTextField(20);
    private final JLabel statusLabel = new JLabel("Ready");

    private final DecimalFormat moneyFmt = new DecimalFormat("#,##0.00");

    public InventoryManagementSystem() {
        super("Inventory Management System");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(900, 560);
        setLocationRelativeTo(null);

        // Table model - non-editable cells by default
        tableModel = new DefaultTableModel(COLUMNS, 0) {
            @Override public boolean isCellEditable(int row, int col) { return false; }
        };
        table = new JTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);

        // Load persisted data
        loadInventory();

        // Build UI
        buildUI();

        // On close -> save and exit
        addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                try {
                    saveInventory();
                } catch (Exception ex) {
                    // ignore, show message then exit
                    JOptionPane.showMessageDialog(InventoryManagementSystem.this, "Failed to save inventory: " + ex.getMessage());
                }
                System.exit(0);
            }
        });
    }

    private void buildUI() {
        JPanel topPanel = new JPanel(new BorderLayout(8,8));
        topPanel.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));

        // Left: input form
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6,6,6,6);
        g.anchor = GridBagConstraints.WEST;

        g.gridx = 0; g.gridy = 0; form.add(new JLabel("SKU:"), g);
        g.gridx = 1; form.add(skuField, g);

        g.gridx = 0; g.gridy = 1; form.add(new JLabel("Name:"), g);
        g.gridx = 1; form.add(nameField, g);

        g.gridx = 0; g.gridy = 2; form.add(new JLabel("Category:"), g);
        g.gridx = 1; form.add(categoryField, g);

        g.gridx = 0; g.gridy = 3; form.add(new JLabel("Quantity:"), g);
        g.gridx = 1; form.add(quantityField, g);

        g.gridx = 0; g.gridy = 4; form.add(new JLabel("Unit Price:"), g);
        g.gridx = 1; form.add(priceField, g);

        JButton addBtn = new JButton("Add Item");
        JButton editBtn = new JButton("Edit Selected");
        JButton deleteBtn = new JButton("Delete Selected");
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btnRow.add(addBtn); btnRow.add(editBtn); btnRow.add(deleteBtn);

        g.gridx = 0; g.gridy = 5; g.gridwidth = 2; form.add(btnRow, g);

        topPanel.add(form, BorderLayout.WEST);

        // Right: search & file actions
        JPanel right = new JPanel(new BorderLayout(6,6));
        JPanel searchRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        searchRow.add(new JLabel("Search:"));
        searchRow.add(searchField);
        right.add(searchRow, BorderLayout.NORTH);

        JPanel fileRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton importBtn = new JButton("Import CSV");
        JButton exportBtn = new JButton("Export CSV");
        JButton saveBtn = new JButton("Save Now");
        fileRow.add(importBtn); fileRow.add(exportBtn); fileRow.add(saveBtn);
        right.add(fileRow, BorderLayout.SOUTH);

        topPanel.add(right, BorderLayout.EAST);

        add(topPanel, BorderLayout.NORTH);

        // Center: table
        add(new JScrollPane(table), BorderLayout.CENTER);

        // Bottom: status bar
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        bottom.add(statusLabel, BorderLayout.WEST);
        add(bottom, BorderLayout.SOUTH);

        // Actions
        addBtn.addActionListener(e -> addItem());
        editBtn.addActionListener(e -> editSelected());
        deleteBtn.addActionListener(e -> deleteSelected());
        importBtn.addActionListener(e -> importCsv());
        exportBtn.addActionListener(e -> exportCsv());
        saveBtn.addActionListener(e -> {
            try { saveInventory(); status("Saved inventory."); } catch (Exception ex) { status("Save failed: " + ex.getMessage()); }
        });

        // Double-click to load item into form
        table.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) loadSelectedIntoForm();
            }
        });

        // Live search/filter
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applyFilter(); }
            public void removeUpdate(DocumentEvent e) { applyFilter(); }
            public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });

        // Friendly column widths
        TableColumnModel cm = table.getColumnModel();
        if (cm.getColumnCount() >= 6) {
            cm.getColumn(0).setPreferredWidth(80);  // SKU
            cm.getColumn(1).setPreferredWidth(220); // Name
            cm.getColumn(2).setPreferredWidth(120); // Category
            cm.getColumn(3).setPreferredWidth(80);  // Quantity
            cm.getColumn(4).setPreferredWidth(100); // Unit Price
            cm.getColumn(5).setPreferredWidth(120); // Total
        }
    }

    // ---------- Actions ----------
    private void addItem() {
        try {
            String sku = skuField.getText().trim();
            String name = nameField.getText().trim();
            String cat = categoryField.getText().trim();
            if (sku.isEmpty() || name.isEmpty()) { status("SKU and Name required."); return; }

            if (skuExists(sku)) {
                status("SKU already exists. Use Edit instead.");
                return;
            }

            int qty = parseInt(quantityField.getText().trim(), "Quantity");
            double price = parseDouble(priceField.getText().trim(), "Unit Price");
            double total = qty * price;
            String ts = nowTimestamp();

            tableModel.addRow(new Object[]{ sku, name, cat, qty, moneyFmt.format(price), moneyFmt.format(total), ts });
            clearForm();
            status("Item added.");
        } catch (IllegalArgumentException ex) {
            status("Error: " + ex.getMessage());
        } catch (Exception ex) {
            status("Add failed: " + ex.getMessage());
        }
    }

    private void editSelected() {
        int viewRow = table.getSelectedRow();
        if (viewRow == -1) { status("Select a row to edit."); return; }
        int modelRow = table.convertRowIndexToModel(viewRow);
        try {
            String sku = skuField.getText().trim();
            String name = nameField.getText().trim();
            String cat = categoryField.getText().trim();
            if (sku.isEmpty() || name.isEmpty()) { status("SKU and Name required."); return; }

            // If SKU changed ensure uniqueness
            String origSku = (String) tableModel.getValueAt(modelRow, 0);
            if (!origSku.equals(sku) && skuExists(sku)) { status("SKU already exists."); return; }

            int qty = parseInt(quantityField.getText().trim(), "Quantity");
            double price = parseDouble(priceField.getText().trim(), "Unit Price");
            double total = qty * price;
            String ts = nowTimestamp();

            tableModel.setValueAt(sku, modelRow, 0);
            tableModel.setValueAt(name, modelRow, 1);
            tableModel.setValueAt(cat, modelRow, 2);
            tableModel.setValueAt(qty, modelRow, 3);
            tableModel.setValueAt(moneyFmt.format(price), modelRow, 4);
            tableModel.setValueAt(moneyFmt.format(total), modelRow, 5);
            tableModel.setValueAt(ts, modelRow, 6);

            clearForm();
            status("Row edited.");
        } catch (IllegalArgumentException ex) {
            status("Error: " + ex.getMessage());
        } catch (Exception ex) {
            status("Edit failed: " + ex.getMessage());
        }
    }

    private void deleteSelected() {
        int viewRow = table.getSelectedRow();
        if (viewRow == -1) { status("Select a row to delete."); return; }
        int modelRow = table.convertRowIndexToModel(viewRow);
        String sku = (String) tableModel.getValueAt(modelRow, 0);
        int yn = JOptionPane.showConfirmDialog(this, "Delete item SKU: " + sku + "?", "Confirm", JOptionPane.YES_NO_OPTION);
        if (yn == JOptionPane.YES_OPTION) {
            tableModel.removeRow(modelRow);
            status("Row deleted.");
        }
    }

    private void loadSelectedIntoForm() {
        int viewRow = table.getSelectedRow();
        if (viewRow == -1) return;
        int modelRow = table.convertRowIndexToModel(viewRow);
        skuField.setText((String) tableModel.getValueAt(modelRow, 0));
        nameField.setText((String) tableModel.getValueAt(modelRow, 1));
        categoryField.setText((String) tableModel.getValueAt(modelRow, 2));
        quantityField.setText(String.valueOf(tableModel.getValueAt(modelRow, 3)));
        priceField.setText(String.valueOf(unformatMoney(String.valueOf(tableModel.getValueAt(modelRow, 4)))));
        status("Loaded row into form.");
    }

    // ---------- CSV Import / Export ----------
    private void importCsv() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path file = fc.getSelectedFile().toPath();
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            if (lines.isEmpty()) { status("File empty."); return; }
            // Assume header in first line optionally
            boolean header = false;
            String first = lines.get(0);
            if (first.toLowerCase().contains("sku") && first.toLowerCase().contains("name")) header = true;
            int start = header ? 1 : 0;
            int added = 0;
            for (int i = start; i < lines.size(); i++) {
                String ln = lines.get(i).trim();
                if (ln.isEmpty()) continue;
                String[] parts = parseCsvLine(ln);
                // Expect at least SKU,Name,Category,Quantity,UnitPrice
                if (parts.length < 5) continue;
                String sku = parts[0].trim();
                String name = parts[1].trim();
                String cat = parts[2].trim();
                int qty = Integer.parseInt(parts[3].trim());
                double price = Double.parseDouble(parts[4].trim());
                double total = qty * price;
                String ts = nowTimestamp();
                if (!skuExists(sku)) {
                    tableModel.addRow(new Object[]{sku, name, cat, qty, moneyFmt.format(price), moneyFmt.format(total), ts});
                    added++;
                } else {
                    // skip duplicates
                }
            }
            status("Imported " + added + " rows from CSV.");
        } catch (Exception ex) {
            status("Import failed: " + ex.getMessage());
        }
    }

    private void exportCsv() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("inventory_export.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path out = fc.getSelectedFile().toPath();
        try {
            List<String> lines = new ArrayList<>();
            lines.add(String.join(",", COLUMNS)); // header
            for (int i = 0; i < tableModel.getRowCount(); i++) {
                String[] row = new String[COLUMNS.length];
                for (int c = 0; c < COLUMNS.length; c++) {
                    row[c] = escapeCsv(String.valueOf(tableModel.getValueAt(i, c)));
                }
                lines.add(String.join(",", row));
            }
            Files.write(out, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            status("Exported to " + out.toString());
        } catch (Exception ex) {
            status("Export failed: " + ex.getMessage());
        }
    }

    // ---------- Persistence to INVENTORY_CSV ----------
    private void loadInventory() {
        tableModel.setRowCount(0); // ensure empty
        try {
            if (!Files.exists(INVENTORY_CSV)) return;
            List<String> lines = Files.readAllLines(INVENTORY_CSV, StandardCharsets.UTF_8);
            if (lines.isEmpty()) return;
            boolean header = false;
            String first = lines.get(0);
            if (first.toLowerCase().contains("sku") && first.toLowerCase().contains("name")) header = true;
            int start = header ? 1 : 0;
            for (int i = start; i < lines.size(); i++) {
                String ln = lines.get(i).trim();
                if (ln.isEmpty()) continue;
                String[] parts = parseCsvLine(ln);
                // Fill columns defensively
                String sku = parts.length>0 ? parts[0] : "";
                String name = parts.length>1 ? parts[1] : "";
                String cat = parts.length>2 ? parts[2] : "";
                String qtyS = parts.length>3 ? parts[3] : "0";
                String priceS = parts.length>4 ? parts[4] : "0";
                String totalS = parts.length>5 ? parts[5] : "0";
                String ts = parts.length>6 ? parts[6] : nowTimestamp();
                int qty = Integer.parseInt(qtyS);
                double price = Double.parseDouble(priceS);
                // store formatted values like in UI
                tableModel.addRow(new Object[]{ sku, name, cat, qty, moneyFmt.format(price), moneyFmt.format(qty*price), ts });
            }
            status("Loaded " + tableModel.getRowCount() + " items.");
        } catch (Exception ex) {
            status("Load failed: " + ex.getMessage());
        }
    }

    private void saveInventory() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(String.join(",", COLUMNS));
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            String[] row = new String[COLUMNS.length];
            for (int c = 0; c < COLUMNS.length; c++) {
                row[c] = escapeCsv(String.valueOf(tableModel.getValueAt(i, c)));
            }
            lines.add(String.join(",", row));
        }
        Files.write(INVENTORY_CSV, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    // ---------- Helpers ----------
    private boolean skuExists(String sku) {
        sku = sku.trim();
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            String s = String.valueOf(tableModel.getValueAt(i, 0));
            if (s.equalsIgnoreCase(sku)) return true;
        }
        return false;
    }

    private int parseInt(String s, String fieldName) {
        if (s.isEmpty()) return 0;
        try { return Integer.parseInt(s); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException(fieldName + " must be an integer."); }
    }

    private double parseDouble(String s, String fieldName) {
        if (s.isEmpty()) return 0.0;
        try { return Double.parseDouble(s); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException(fieldName + " must be a number."); }
    }

    private void clearForm() {
        skuField.setText("");
        nameField.setText("");
        categoryField.setText("");
        quantityField.setText("");
        priceField.setText("");
    }

    private void status(String s) {
        statusLabel.setText(s);
    }

    private String nowTimestamp() {
        return java.time.LocalDateTime.now().toString().replace('T', ' ');
    }

    private String escapeCsv(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    // Basic CSV parser that supports quoted fields (simple)
    private String[] parseCsvLine(String line) {
        List<String> out = new ArrayList<>();
        boolean inQuotes = false;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') { // escaped quote
                        cur.append('"'); i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cur.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    out.add(cur.toString());
                    cur.setLength(0);
                } else {
                    cur.append(ch);
                }
            }
        }
        out.add(cur.toString());
        return out.toArray(new String[0]);
    }

    private double unformatMoney(String s) {
        if (s == null) return 0.0;
        try {
            String cleaned = s.replaceAll("[^0-9.\\-]", "");
            return Double.parseDouble(cleaned);
        } catch (Exception e) { return 0.0; }
    }

    private void applyFilter() {
        String q = searchField.getText().trim();
        TableRowSorter<TableModel> sorter = (TableRowSorter<TableModel>) table.getRowSorter();
        if (sorter == null) {
            sorter = new TableRowSorter<>(tableModel);
            table.setRowSorter(sorter);
        }
        if (q.isEmpty()) {
            sorter.setRowFilter(null);
            status("Ready");
        } else {
            // filter SKU or Name or Category (case-insensitive)
            sorter.setRowFilter(RowFilter.regexFilter("(?i)" + Pattern.quote(q), 0, 1, 2));
            status("Filter: " + q);
        }
    }

    // ---------- Main ----------
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            InventoryManagementSystem app = new InventoryManagementSystem();
            app.setVisible(true);
        });
    }
}
