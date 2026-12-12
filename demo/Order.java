public class Order {
    private static final int DISCOUNT_THRESHOLD = 3500;
    private static final int DISCOUNT_PERCENT = 10;

    private final int number;
    private final String customer;
    private final OrderLine[] lines;

    public Order(int number, String customer, OrderLine... lines) {
        this.number = number;
        this.customer = customer;
        this.lines = lines;
    }

    public int getNumber() {
        return number;
    }

    public String getCustomer() {
        return customer;
    }

    public OrderLine[] getLines() {
        return lines;
    }

    public int getBookCount() {
        int bookCount = 0;
        for (OrderLine line : lines) {
            bookCount += line.getQuantity();
        }
        return bookCount;
    }

    public int getSubtotal() {
        int subtotal = 0;
        for (OrderLine line : lines) {
            subtotal += line.getTotal();
        }
        return subtotal;
    }

    public int getDiscountPercent() {
        return getSubtotal() >= DISCOUNT_THRESHOLD ? DISCOUNT_PERCENT : 0;
    }

    public int getDiscount() {
        return getSubtotal() * getDiscountPercent() / 100;
    }

    public int getTotal() {
        return getSubtotal() - getDiscount();
    }
}
