public class BookFairDemo {
    private static final String DIVIDER = "--------------------------------------------------------";

    public static void main(String[] args) {
        Book javaBook = new Book("Java с нуля", 850);
        Book algorithmsBook = new Book("Задачи по алгоритмам", 1200);
        Book sqlBook = new Book("Практикум по SQL", 650);

        Order order = new Order(104, "Мария",
                new OrderLine(javaBook, 2),
                new OrderLine(algorithmsBook, 1),
                new OrderLine(sqlBook, 2));
        printReceipt(order);
    }

    private static void printReceipt(Order order) {
        System.out.println("                  КНИЖНАЯ ЯРМАРКА");
        System.out.printf("Заказ № %d  ·  Покупатель: %s%n", order.getNumber(), order.getCustomer());
        System.out.println(DIVIDER);
        System.out.printf("%-26s %5s %10s %12s%n", "Книга", "Шт.", "Цена, ₽", "Сумма, ₽");
        for (OrderLine line : order.getLines()) {
            printLine(line);
        }
        System.out.println(DIVIDER);
        System.out.printf("Всего книг: %d%n", order.getBookCount());
        System.out.printf("Сумма без скидки: %d ₽%n", order.getSubtotal());
        System.out.printf("Скидка (%d%%): %d ₽%n", order.getDiscountPercent(), order.getDiscount());
        System.out.printf("К ОПЛАТЕ: %d ₽%n", order.getTotal());
    }

    private static void printLine(OrderLine line) {
        Book book = line.getBook();
        int lineTotal = line.getTotal();
        System.out.printf("%-26s %5d %10d %12d%n",
                book.getTitle(), line.getQuantity(), book.getPrice(), lineTotal);
    }
}
