package net.buildtheearth.buildteamtools.modules.network.api;

import net.buildtheearth.buildteamtools.BuildTeamTools;
import okhttp3.*;
import org.jetbrains.annotations.NotNull;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * A helper class to allow for smoother API usage
 */
public class API {

    private static final OkHttpClient httpClient = new OkHttpClient().newBuilder()
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(30, TimeUnit.SECONDS)
            .build();

    /**
     * A callback function to be able to handle the result of an API request
     */
    public interface ApiResponseCallback {
        void onResponse(String response);

        void onFailure(IOException e);
    }

    /**
     * Sends a get request to an API
     *
     * @param url The URL to perform a get request on
     * @return The result of the get request as a string
     * @throws IOException When something went wrong performing the get request
     */
    public static String get(String url) throws IOException {
        Request request = createRequestBuilder(url).build();

        try (Response response = httpClient.newCall(request).execute()) {
            return readResponse(response);
        }
    }

    /**
     * Sends an asynchronous get request to an API
     *
     * @param url The URL to perform a get request on
     */
    public static void getAsync(String url, ApiResponseCallback callback) {
        Request request = createRequestBuilder(url).build();

        enqueueAsync(request, callback);
    }


    /**
     * Sends a put request to an API
     *
     * @param url         The URL to perform a put request on
     * @param requestBody The request body to include in the put request
     * @return The result of the put request as a string
     * @throws IOException When something went wrong performing the put request
     */
    public static String put(String url, RequestBody requestBody) throws IOException {
        Request request = createRequestBuilder(url)
                .put(requestBody)
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            return readResponse(response);
        }
    }

    /**
     * Sends an asynchronous put request to an API
     *
     * @param url         The URL to perform a put request on
     * @param requestBody The request body to include in the put request
     * @param callback    The callback to handle the API response or failure
     */
    public static void putAsync(String url, RequestBody requestBody, ApiResponseCallback callback) {
        Request request = createRequestBuilder(url)
                .put(requestBody)
                .build();

        enqueueAsync(request, callback);
    }

    /**
     * Sends a post request to an API
     *
     * @param url         The URL to perform a post request on
     * @param requestBody The request body to include in the post request
     * @return The result of the post request as a string
     * @throws IOException When something went wrong performing the post request
     */
    public static String post(String url, RequestBody requestBody) throws IOException {
        Request request = createRequestBuilder(url)
                .post(requestBody)
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            return readResponse(response);
        }
    }

    /**
     * Sends an asynchronous post request to an API
     *
     * @param url         The URL to perform a post request on
     * @param requestBody The request body to include in the post request
     * @param callback    The callback to handle the API response or failure
     */
    public static void postAsync(String url, RequestBody requestBody, ApiResponseCallback callback) {
        Request request = createRequestBuilder(url)
                .post(requestBody)
                .build();

        enqueueAsync(request, callback);
    }

    /**
     * Sends a delete request to an API with a request body
     *
     * @param url         The URL to perform a delete request on
     * @param requestBody The request body to include in the delete request
     * @return The result of the delete request as a string
     * @throws IOException When something went wrong performing the delete request
     */
    public static String delete(String url, RequestBody requestBody) throws IOException {
        Request request = createRequestBuilder(url)
                .delete(requestBody)
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            return readResponse(response);
        }
    }

    /**
     * Sends an asynchronous delete request to an API with a request body
     *
     * @param url         The URL to perform a delete request on
     * @param requestBody The request body to include in the delete request
     * @param callback    The callback to handle the API response or failure
     */
    public static void deleteAsync(String url, RequestBody requestBody, ApiResponseCallback callback) {
        Request request = createRequestBuilder(url)
                .delete(requestBody)
                .build();

        enqueueAsync(request, callback);
    }


    public static JSONArray createJSONArray(String jsonString) {
        if (jsonString == null || jsonString.isEmpty()) {
            return new JSONArray();
        }
        try {
            return new JSONArray(jsonString);
        } catch (JSONException e) {
            BuildTeamTools.getInstance().getComponentLogger().error("Failed to parse JSON Array.", e);
            return new JSONArray();
        }
    }

    public static JSONObject createJSONObject(String jsonString) {
        if (jsonString == null || jsonString.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(jsonString);
        } catch (JSONException e) {
            BuildTeamTools.getInstance().getComponentLogger().error("Failed to parse JSON Object.", e);
            return new JSONObject();
        }
    }

    private static Request.Builder createRequestBuilder(String url) {
        return new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent());
    }

    private static String readResponse(Response response) throws IOException {
        boolean successful = response.isSuccessful();
        String responseBody;
        try {
            ResponseBody body = response.body();
            responseBody = body.string();
        } catch (IOException e) {
            if (!successful) {
                throw new IOException(httpStatusMessage(response)
                        + ": could not read response body: " + e.getMessage(), e);
            }
            throw e;
        }

        if (!successful) {
            String message = httpStatusMessage(response);
            if (responseBody.isBlank()) {
                message += ": empty response body";
            } else {
                message += ": " + responseBody;
            }
            throw new IOException(message);
        }

        return responseBody;
    }

    private static String httpStatusMessage(Response response) {
        String message = "HTTP " + response.code();
        if (!response.message().isBlank()) {
            message += " " + response.message();
        }
        return message;
    }

    private static void enqueueAsync(Request request, ApiResponseCallback callback) {
        httpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onResponse(@NotNull Call call, @NotNull Response response) {
                try (response) {
                    try {
                        callback.onResponse(readResponse(response));
                    } catch (IOException e) {
                        callback.onFailure(e);
                    }
                }
            }

            @Override
            public void onFailure(@NotNull Call call, @NotNull IOException e) {
                callback.onFailure(e);
            }
        });
    }

    /**
     * Builds the User-Agent on each request so config reloads of {@code contact-email} apply.
     */
    private static String userAgent() {
        BuildTeamTools plugin = BuildTeamTools.getInstance();
        if (plugin == null) {
            return "BuildTeamTools";
        }
        return "BuildTeamTools/"
                + plugin.getPluginMeta().getVersion()
                + " (contact: "
                + plugin.getMainConfig().contactEmail()
                + ")";
    }

}
