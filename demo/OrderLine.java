public class OrderLine {
    private final Book book;
    private final int quantity;

    public OrderLine(Book book, int quantity) {
        this.book = book;
        this.quantity = quantity;
    }

    public Book getBook() {
        return book;
    }

    public int getQuantity() {
        return quantity;
    }

    public int getTotal() {
        return book.getPrice() * quantity;
    }
}
