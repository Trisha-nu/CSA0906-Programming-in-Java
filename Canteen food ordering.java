package javaapplication1;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
class InsufficientStockException extends Exception {
    public InsufficientStockException(String message) {
        super(message);
    }
}
class InvalidOrderException extends Exception {
    public InvalidOrderException(String message) {
        super(message);
    }
}
abstract class User {
    protected int userId;
    protected String name;
    protected String email;
    protected String role;

    public User(int userId, String name, String email, String role) {
        this.userId = userId;
        this.name = name;
        this.email = email;
        this.role = role;
    }

    public int getUserId() { return userId; }
    public String getName() { return name; }
    public String getRole() { return role; }
    public abstract double getDiscountRate(); // Polymorphic behavior
}

class Customer extends User {
    public Customer(int userId, String name, String email, String role) {
        super(userId, name, email, role);
    }

    @Override
    public double getDiscountRate() {
        if ("FACULTY".equalsIgnoreCase(role)) return 0.05; 
        return 0.0;
    }
}

class FoodItem {
    private int itemId;
    private String name;
    private String category;
    private double price;
    private int stock;

    public FoodItem(int itemId, String name, String category, double price, int stock) {
        this.itemId = itemId;
        this.name = name;
        this.category = category;
        this.price = price;
        this.stock = stock;
    }

    public int getItemId() { return itemId; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public double getPrice() { return price; }
    public int getStock() { return stock; }
}

class OrderItem {
    private FoodItem item;
    private int quantity;

    public OrderItem(FoodItem item, int quantity) {
        this.item = item;
        this.quantity = quantity;
    }

    public FoodItem getItem() { return item; }
    public int getQuantity() { return quantity; }
    public double getSubtotal() { return item.getPrice() * quantity; }
}

// 3. Database Connectivity Helper (CO5)
class DatabaseHelper {
    private static final String URL = "jdbc:mysql://localhost:3306/canteen_db";
    private static final String USER = "root";
    private static final String PASS = "12345"; // Configured with your root password

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASS);
    }

    // Uses Collection Framework (CO2)
    public static List<FoodItem> fetchMenuItems() {
        List<FoodItem> items = new ArrayList<>();
        String query = "SELECT * FROM menu_items WHERE stock > 0";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(query);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                items.add(new FoodItem(
                    rs.getInt("item_id"),
                    rs.getString("name"),
                    rs.getString("category"),
                    rs.getDouble("price"),
                    rs.getInt("stock")
                ));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return items;
    }
}

// 4. Multithreading & Synchronization Manager (CO3)
class OrderManager {
    private static final Object lock = new Object();

    public static int placeOrder(Customer customer, List<OrderItem> items) 
            throws InsufficientStockException, SQLException, InvalidOrderException {
        
        if (items == null || items.isEmpty()) {
            throw new InvalidOrderException("Cart cannot be empty.");
        }

        synchronized (lock) { // Thread synchronization
            try (Connection conn = DatabaseHelper.getConnection()) {
                conn.setAutoCommit(false); // Begin transaction

                // Check stock availability
                for (OrderItem oi : items) {
                    String checkSql = "SELECT stock FROM menu_items WHERE item_id = ? FOR UPDATE";
                    try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                        ps.setInt(1, oi.getItem().getItemId());
                        ResultSet rs = ps.executeQuery();
                        if (rs.next()) {
                            int availableStock = rs.getInt("stock");
                            if (availableStock < oi.getQuantity()) {
                                conn.rollback();
                                throw new InsufficientStockException("Insufficient stock for: " + oi.getItem().getName());
                            }
                        }
                    }
                }

                // Calculate total with polymorphic discount
                double rawTotal = items.stream().mapToDouble(OrderItem::getSubtotal).sum();
                double finalAmount = rawTotal * (1.0 - customer.getDiscountRate());

                // Insert into orders table
                String orderSql = "INSERT INTO orders (user_id, total_amount, status) VALUES (?, ?, 'COMPLETED')";
                int orderId = 0;
                try (PreparedStatement ps = conn.prepareStatement(orderSql, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, customer.getUserId());
                    ps.setDouble(2, finalAmount);
                    ps.executeUpdate();
                    ResultSet rs = ps.getGeneratedKeys();
                    if (rs.next()) orderId = rs.getInt(1);
                }

                // Deduct stock & save line items
                String updateStockSql = "UPDATE menu_items SET stock = stock - ? WHERE item_id = ?";
                String insertItemSql = "INSERT INTO order_items (order_id, item_id, quantity, subtotal) VALUES (?, ?, ?, ?)";

                for (OrderItem oi : items) {
                    try (PreparedStatement psStock = conn.prepareStatement(updateStockSql);
                         PreparedStatement psItem = conn.prepareStatement(insertItemSql)) {
                        
                        psStock.setInt(1, oi.getQuantity());
                        psStock.setInt(2, oi.getItem().getItemId());
                        psStock.executeUpdate();

                        psItem.setInt(1, orderId);
                        psItem.setInt(2, oi.getItem().getItemId());
                        psItem.setInt(3, oi.getQuantity());
                        psItem.setDouble(4, oi.getSubtotal());
                        psItem.executeUpdate();
                    }
                }

                conn.commit(); // Commit transaction
                return orderId;
            }
        }
    }
}

// 5. GUI & Main Entry Point (CO4)
public class JavaApplication1 extends JFrame {
    private JTable menuTable;
    private DefaultTableModel menuModel;
    private DefaultTableModel cartModel;
    private List<FoodItem> currentMenuList;
    private List<OrderItem> cartList = new ArrayList<>();
    private JLabel totalLabel;
    private Customer activeUser;

    public JavaApplication1() {
        activeUser = new Customer(1, "Alice Student", "alice@college.edu", "STUDENT");

        setTitle("College Canteen Ordering & Billing System");
        setSize(850, 550);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));

        // Menu Panel
        JPanel menuPanel = new JPanel(new BorderLayout(5, 5));
        menuPanel.setBorder(BorderFactory.createTitledBorder("Food Menu"));
        menuModel = new DefaultTableModel(new String[]{"ID", "Item Name", "Category", "Price (INR)", "Stock"}, 0);
        menuTable = new JTable(menuModel);
        loadMenuData();
        menuPanel.add(new JScrollPane(menuTable), BorderLayout.CENTER);

        JPanel controlPanel = new JPanel(new FlowLayout());
        JTextField qtyField = new JTextField("1", 5);
        JButton addToCartBtn = new JButton("Add to Cart");
        controlPanel.add(new JLabel("Qty:"));
        controlPanel.add(qtyField);
        controlPanel.add(addToCartBtn);
        menuPanel.add(controlPanel, BorderLayout.SOUTH);

        // Cart Panel
        JPanel cartPanel = new JPanel(new BorderLayout(5, 5));
        cartPanel.setBorder(BorderFactory.createTitledBorder("Your Order Cart"));
        cartModel = new DefaultTableModel(new String[]{"Item Name", "Qty", "Subtotal (INR)"}, 0);
        JTable cartTable = new JTable(cartModel);
        cartPanel.add(new JScrollPane(cartTable), BorderLayout.CENTER);

        JPanel checkoutPanel = new JPanel(new GridLayout(2, 1, 5, 5));
        totalLabel = new JLabel("Total: INR 0.00", SwingConstants.CENTER);
        JButton checkoutBtn = new JButton("Place Order & Generate Bill");
        checkoutPanel.add(totalLabel);
        checkoutPanel.add(checkoutBtn);
        cartPanel.add(checkoutPanel, BorderLayout.SOUTH);

        add(menuPanel, BorderLayout.CENTER);
        add(cartPanel, BorderLayout.EAST);

        // Action: Add Item to Cart
        addToCartBtn.addActionListener(e -> {
            int selectedRow = menuTable.getSelectedRow();
            if (selectedRow == -1) {
                JOptionPane.showMessageDialog(this, "Please select an item from the menu table first.");
                return;
            }
            try {
                int qty = Integer.parseInt(qtyField.getText().trim());
                if (qty <= 0) {
                    JOptionPane.showMessageDialog(this, "Quantity must be greater than zero.");
                    return;
                }
                FoodItem selectedItem = currentMenuList.get(selectedRow);
                OrderItem orderItem = new OrderItem(selectedItem, qty);
                cartList.add(orderItem);
                cartModel.addRow(new Object[]{selectedItem.getName(), qty, orderItem.getSubtotal()});
                updateTotal();
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Please enter a valid integer for quantity.");
            }
        });

        // Action: Multithreaded Checkout
        checkoutBtn.addActionListener(e -> {
            if (cartList.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Your cart is empty.");
                return;
            }
            new Thread(() -> {
                try {
                    int orderId = OrderManager.placeOrder(activeUser, cartList);
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(this, "Order #" + orderId + " placed successfully!\nBill generated.");
                        cartList.clear();
                        cartModel.setRowCount(0);
                        loadMenuData();
                        updateTotal();
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, ex.getMessage(), "Order Failed", JOptionPane.ERROR_MESSAGE));
                }
            }).start();
        });
    }

    private void loadMenuData() {
        menuModel.setRowCount(0);
        currentMenuList = DatabaseHelper.fetchMenuItems();
        for (FoodItem item : currentMenuList) {
            menuModel.addRow(new Object[]{item.getItemId(), item.getName(), item.getCategory(), item.getPrice(), item.getStock()});
        }
    }

    private void updateTotal() {
        double total = cartList.stream().mapToDouble(OrderItem::getSubtotal).sum();
        totalLabel.setText(String.format("Total: INR %.2f", total));
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new JavaApplication1().setVisible(true));
    }
}
