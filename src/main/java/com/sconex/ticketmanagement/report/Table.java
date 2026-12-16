package com.sconex.ticketmanagement.report;

import java.util.List;

public record Table(String name, List<String> headers, List<List<Object>> rows) {
}
