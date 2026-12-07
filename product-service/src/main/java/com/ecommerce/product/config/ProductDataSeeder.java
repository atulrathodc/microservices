package com.ecommerce.product.config;

import com.ecommerce.product.readmodel.ProductViewRepository;
import com.ecommerce.product.service.ProductEventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class ProductDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductDataSeeder.class);

    private final ProductViewRepository viewRepository;
    private final ProductEventService productEventService;

    public ProductDataSeeder(ProductViewRepository viewRepository, ProductEventService productEventService) {
        this.viewRepository = viewRepository;
        this.productEventService = productEventService;
    }

    @Override
    public void run(String... args) {
        if (viewRepository.count() > 0) {
            return;
        }
        log.info("Seeding initial product catalog via Event Sourcing...");
        productEventService.createProduct(
                "Mechanical Keyboard 75%",
                "Hot-swappable aluminum gasket-mount keyboard with tactile switches and RGB backlight.",
                "Electronics",
                new BigDecimal("149.99"),
                25,
                "https://images.unsplash.com/photo-1595225476474-87563907a212?w=600&q=80"
        );
        productEventService.createProduct(
                "Noise-Cancelling Headphones",
                "Over-ear studio wireless headphones with 40-hour battery life and spatial audio.",
                "Audio",
                new BigDecimal("299.00"),
                18,
                "https://images.unsplash.com/photo-1505740420928-5e560c06d30e?w=600&q=80"
        );
        productEventService.createProduct(
                "4K USB-C Monitor 27\"",
                "IPS HDR400 display with 90W power delivery and color-calibrated sRGB panel.",
                "Electronics",
                new BigDecimal("449.50"),
                12,
                "https://images.unsplash.com/photo-1527443224154-c4a3942d3acf?w=600&q=80"
        );
        productEventService.createProduct(
                "Ergonomic Desk Chair",
                "Breathable mesh lumbar support chair with 4D armrests and tilt lock.",
                "Furniture",
                new BigDecimal("389.00"),
                9,
                "https://images.unsplash.com/photo-1580480055273-228ff5388ef8?w=600&q=80"
        );
        productEventService.createProduct(
                "Pour-Over Coffee Kit",
                "Precision gooseneck kettle, borosilicate glass carafe, and ceramic dripper.",
                "Home",
                new BigDecimal("84.00"),
                34,
                "https://images.unsplash.com/photo-1517668808822-9ebb02f2a0e6?w=600&q=80"
        );
        productEventService.createProduct(
                "Minimalist Leather Backpack",
                "Full-grain weather-resistant commuter backpack with padded 16\" laptop sleeve.",
                "Accessories",
                new BigDecimal("179.00"),
                15,
                "https://images.unsplash.com/photo-1553062407-98eeb64c6a62?w=600&q=80"
        );
        productEventService.createProduct(
                "Smart Desk Lamp",
                "Dimmable LED architect lamp with wireless Qi charging pad and warm-to-cool tuning.",
                "Home",
                new BigDecimal("69.99"),
                40,
                "https://images.unsplash.com/photo-1507473885765-e6ed057f782c?w=600&q=80"
        );
        productEventService.createProduct(
                "USB-C NVMe SSD 2TB",
                "Pocket-sized rugged external SSD with 2000 MB/s read speeds.",
                "Electronics",
                new BigDecimal("199.99"),
                22,
                "https://images.unsplash.com/photo-1597872200969-2b65d56bd16b?w=600&q=80"
        );

        // Additional Electronics
        seed("Wireless Ergonomic Mouse", "Silent optical sensor with MagSpeed scroll wheel and 3-device Bluetooth switching.", "Electronics", "89.00", 35, "mouse");
        seed("Thunderbolt 4 Docking Station", "12-in-1 aluminum dock supporting dual 4K60Hz displays and 2.5Gb Ethernet.", "Electronics", "229.00", 14, "dock");
        seed("4K Streaming Webcam", "STARVIS sensor webcam with auto-framing, dual beamforming mics, and privacy shutter.", "Electronics", "139.00", 28, "webcam");

        // Additional Audio
        seed("True Wireless ANC Earbuds", "Adaptive noise cancellation earbuds with wireless charging case and IPX5 rating.", "Audio", "169.00", 42, "earbuds");
        seed("USB-C Studio Condenser Mic", "Broadcast-grade cardioid microphone with built-in pop filter and gain dial.", "Audio", "129.99", 19, "microphone");
        seed("Portable Bluetooth Speaker", "360-degree waterproof speaker with deep bass radiator and 24-hour playtime.", "Audio", "119.00", 30, "speaker");
        seed("Bookshelf Studio Monitors (Pair)", "Active 5-inch Kevlar cone speakers with balanced TRS and RCA inputs.", "Audio", "279.00", 11, "monitors");

        // Additional Furniture
        seed("Motorized Standing Desk", "Dual-motor walnut laminate standing desk with 4 height memory presets.", "Furniture", "549.00", 7, "standing-desk");
        seed("Minimalist Oak Bookshelf", "5-tier solid oak ladder bookcase with matte black steel frame.", "Furniture", "219.00", 13, "bookshelf");
        seed("Mid-Century Accent Lounge Chair", "Tufted boucle upholstered reading chair with tapered walnut legs.", "Furniture", "329.00", 6, "lounge-chair");

        // Additional Home
        seed("HEPA Smart Air Purifier", "Whisper-quiet H13 True HEPA purifier for rooms up to 500 sq ft with AQI sensor.", "Home", "159.00", 20, "air-purifier");
        seed("Cast Iron Dutch Oven 5.5 Qt", "Enameled heavy-duty cocotte for slow-braising, sourdough baking, and roasting.", "Home", "114.50", 17, "dutch-oven");
        seed("Ceramic Espresso Cup Set (4pc)", "Hand-glazed double-walled stoneware demitasse cups with bamboo saucers.", "Home", "42.00", 45, "espresso-cups");

        // Additional Accessories
        seed("Polarized Aviator Sunglasses", "Lightweight titanium frames with UV400 anti-reflective polarized lenses.", "Accessories", "124.00", 29, "sunglasses");
        seed("Minimalist Field Watch", "Sapphire crystal quartz wristwatch with brushed steel case and NATO strap.", "Accessories", "189.00", 16, "field-watch");
        seed("RFID Slim Card Wallet", "Vegetable-tanned leather bi-fold wallet holding up to 8 cards and folded bills.", "Accessories", "49.00", 50, "card-wallet");

        // Fashion
        seed("Merino Wool Crewneck Sweater", "Breathable extra-fine Australian merino knit sweater in charcoal heather.", "Fashion", "115.00", 24, "merino-sweater");
        seed("Classic Canvas Low Sneakers", "Vulcanized rubber sole everyday sneakers with cushioned cork footbed.", "Fashion", "78.00", 33, "canvas-sneakers");
        seed("Waterproof Tech Shell Jacket", "3-layer seam-sealed breathable rain shell with pit zips and storm hood.", "Fashion", "198.00", 14, "shell-jacket");
        seed("Organic Cotton Overshirt", "Heavyweight brushed twill overshirt with horn buttons and chest pockets.", "Fashion", "88.00", 27, "cotton-overshirt");

        // Fitness
        seed("Adjustable Dumbbell Set (24kg)", "Space-saving dial-adjust dumbbells switching from 2.5kg to 24kg in seconds.", "Fitness", "269.00", 10, "dumbbells");
        seed("Natural Cork Yoga Mat 6mm", "Antimicrobial non-slip cork surface with high-density tree rubber base.", "Fitness", "68.00", 36, "yoga-mat");
        seed("Insulated Stainless Bottle 1L", "Triple-wall vacuum insulated flask keeping drinks cold for 24h or hot for 12h.", "Fitness", "36.00", 60, "water-bottle");
        seed("Smart Jump Rope Counter", "Tangle-free steel cable speed rope with LED handle tracking jumps and calories.", "Fitness", "32.50", 44, "jump-rope");

        // Books
        seed("Designing Data-Intensive Apps", "Essential deep dive into distributed systems, replication, event logs, and stream processing.", "Books", "48.00", 38, "ddia-book");
        seed("Domain-Driven Design Distilled", "Practical guide to bounded contexts, aggregates, domain events, and strategic design.", "Books", "34.99", 41, "ddd-book");
        seed("Microservices Patterns", "Comprehensive handbook on Saga orchestration, CQRS, Event Sourcing, and API gateways.", "Books", "44.50", 29, "microservices-book");
        seed("Kafka: The Definitive Guide", "Complete reference for building real-time event streaming pipelines with Apache Kafka.", "Books", "46.00", 31, "kafka-book");

        log.info("Seeded 36 event-sourced products across 8 categories.");
    }

    private void seed(String name, String description, String category, String price, int stock, String imageSeed) {
        productEventService.createProduct(
                name,
                description,
                category,
                new BigDecimal(price),
                stock,
                "https://picsum.photos/seed/" + imageSeed + "/600/400"
        );
    }
}
