package com.Minh.backend.service;

import com.Minh.backend.dto.request.CheckoutPayRequest;
import com.Minh.backend.dto.request.CreatePackageOrderRequest;
import com.Minh.backend.dto.response.CheckoutPayResponse;
import com.Minh.backend.dto.response.EasyBooksPackageResponse;
import com.Minh.backend.dto.response.InvoiceResponse;

import java.util.List;

public interface CheckoutService {

    List<EasyBooksPackageResponse> getPackages();

    InvoiceResponse createPackageOrder(String username, CreatePackageOrderRequest request);

    CheckoutPayResponse payOrder(String username, boolean isAdmin, Long invoiceId, CheckoutPayRequest request);
}
