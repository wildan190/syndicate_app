defmodule SyndicCore.Storage.S3Client do
  @moduledoc """
  S3-compatible Object Storage client (Nevacloud / Cloudflare R2 / MinIO / AWS S3)
  using AWS SigV4 and path-style addressing.

  Dua mode akses:
    * Server-proxied (`put_object/3`, `get_object/1`) — byte lewat server Elixir.
      Dipakai untuk media lama (foto & dokumen).
    * Presigned URL (`presign_put/2`, `presign_get/2`) — server hanya menandatangani,
      byte langsung mengalir antara klien dan object storage (bandwidth server nol).
      Dipakai untuk voice note E2EE.

  `delete_object/1` dipakai oleh retention worker untuk membersihkan blob voice note
  yang sudah kedaluwarsa.
  """

  @algorithm "AWS4-HMAC-SHA256"
  @unsigned_payload "UNSIGNED-PAYLOAD"

  # ---------------------------------------------------------------------------
  # Server-proxied object access (media lama)
  # ---------------------------------------------------------------------------

  def put_object(key, binary, content_type) when is_binary(key) and is_binary(binary) do
    cfg = config()
    url = object_url(cfg, key)

    case Req.put(url,
           body: binary,
           headers: [{"content-type", content_type || "application/octet-stream"}],
           aws_sigv4: sigv4_opts(cfg)
         ) do
      {:ok, %Req.Response{status: status}} when status in 200..299 ->
        {:ok, %{key: key, url: url}}

      {:ok, %Req.Response{status: status, body: body}} ->
        {:error, {:s3_error, status, body}}

      {:error, reason} ->
        {:error, reason}
    end
  end

  def get_object(key) when is_binary(key) do
    cfg = config()
    url = object_url(cfg, key)

    case Req.get(url, aws_sigv4: sigv4_opts(cfg)) do
      {:ok, %Req.Response{status: 200, body: body, headers: headers}} ->
        content_type =
          headers
          |> Map.get("content-type", ["application/octet-stream"])
          |> List.first()

        {:ok, body, content_type}

      {:ok, %Req.Response{status: status}} ->
        {:error, {:s3_error, status}}

      {:error, reason} ->
        {:error, reason}
    end
  end

  @doc "Menghapus objek. Sukses bila objek terhapus atau memang sudah tidak ada (404)."
  def delete_object(key) when is_binary(key) do
    cfg = config()
    url = object_url(cfg, key)

    case Req.delete(url, aws_sigv4: sigv4_opts(cfg)) do
      {:ok, %Req.Response{status: status}} when status in 200..299 ->
        :ok

      {:ok, %Req.Response{status: 404}} ->
        :ok

      {:ok, %Req.Response{status: status, body: body}} ->
        {:error, {:s3_error, status, body}}

      {:error, reason} ->
        {:error, reason}
    end
  end

  # ---------------------------------------------------------------------------
  # Presigned URL (query-string SigV4) — untuk voice note
  # ---------------------------------------------------------------------------

  @doc """
  URL presigned untuk klien mengunggah objek langsung (HTTP PUT).
  `expires_seconds` default 900 detik (15 menit).
  """
  def presign_put(key, expires_seconds \\ 900) when is_binary(key) do
    {:ok, presign(:put, key, expires_seconds)}
  end

  @doc """
  URL presigned untuk klien mengunduh objek langsung (HTTP GET).
  `expires_seconds` default 900 detik (15 menit).
  """
  def presign_get(key, expires_seconds \\ 900) when is_binary(key) do
    {:ok, presign(:get, key, expires_seconds)}
  end

  defp presign(method, key, expires_seconds) do
    cfg = config()
    now = DateTime.utc_now()
    amz_date = Calendar.strftime(now, "%Y%m%dT%H%M%SZ")
    date_stamp = String.slice(amz_date, 0, 8)
    scope = "#{date_stamp}/#{cfg.region}/s3/aws4_request"
    host = host_header(cfg.endpoint)

    path =
      [cfg.bucket | String.split(String.trim_leading(key, "/"), "/")]
      |> Enum.map_join("/", &uri_encode/1)
      |> then(&"/#{&1}")

    base_params = [
      {"X-Amz-Algorithm", @algorithm},
      {"X-Amz-Credential", "#{cfg.access_key_id}/#{scope}"},
      {"X-Amz-Date", amz_date},
      {"X-Amz-Expires", Integer.to_string(expires_seconds)},
      {"X-Amz-SignedHeaders", "host"}
    ]

    params =
      case method do
        :put -> base_params ++ [{"X-Amz-Content-Sha256", @unsigned_payload}]
        _ -> base_params
      end

    canonical_query =
      params
      |> Enum.sort_by(fn {k, _v} -> k end)
      |> Enum.map_join("&", fn {k, v} -> "#{uri_encode(k)}=#{uri_encode(v)}" end)

    canonical_request =
      Enum.join(
        [
          method |> to_string() |> String.upcase(),
          path,
          canonical_query,
          "host:#{host}\n",
          "host",
          @unsigned_payload
        ],
        "\n"
      )

    string_to_sign =
      Enum.join([@algorithm, amz_date, scope, sha256_hex(canonical_request)], "\n")

    signature =
      cfg.secret_access_key
      |> signing_key(date_stamp, cfg.region, "s3")
      |> sign(string_to_sign)
      |> Base.encode16(case: :lower)

    "#{String.trim_trailing(cfg.endpoint, "/")}#{path}?#{canonical_query}&X-Amz-Signature=#{signature}"
  end

  # ---------------------------------------------------------------------------
  # Helpers
  # ---------------------------------------------------------------------------

  defp object_url(cfg, key) do
    clean_key = String.trim_leading(key, "/")
    endpoint = String.trim_trailing(cfg.endpoint, "/")
    "#{endpoint}/#{cfg.bucket}/#{clean_key}"
  end

  defp sigv4_opts(cfg) do
    [
      access_key_id: cfg.access_key_id,
      secret_access_key: cfg.secret_access_key,
      service: :s3,
      region: cfg.region
    ]
  end

  defp host_header(endpoint) do
    uri = URI.parse(endpoint)
    default_port = if uri.scheme == "https", do: 443, else: 80

    if uri.port && uri.port != default_port do
      "#{uri.host}:#{uri.port}"
    else
      uri.host
    end
  end

  # Percent-encoding RFC3986: hanya A-Za-z0-9 - _ . ~ yang dibiarkan.
  defp uri_encode(value) do
    value
    |> :binary.bin_to_list()
    |> Enum.map_join("", fn char ->
      if unreserved?(char) do
        <<char>>
      else
        "%" <> Base.encode16(<<char>>, case: :upper)
      end
    end)
  end

  defp unreserved?(c) do
    (c >= ?A and c <= ?Z) or (c >= ?a and c <= ?z) or (c >= ?0 and c <= ?9) or
      c in [?-, ?_, ?., ?~]
  end

  defp signing_key(secret_access_key, date_stamp, region, service) do
    ("AWS4" <> secret_access_key)
    |> sign(date_stamp)
    |> sign(region)
    |> sign(service)
    |> sign("aws4_request")
  end

  defp sign(key, data), do: :crypto.mac(:hmac, :sha256, key, data)

  defp sha256_hex(data), do: :crypto.hash(:sha256, data) |> Base.encode16(case: :lower)

  defp config do
    %{
      access_key_id: System.fetch_env!("AWS_ACCESS_KEY_ID"),
      secret_access_key: System.fetch_env!("AWS_SECRET_ACCESS_KEY"),
      region: System.get_env("AWS_DEFAULT_REGION", "us-east-1"),
      bucket: System.fetch_env!("AWS_BUCKET"),
      endpoint: System.fetch_env!("AWS_ENDPOINT")
    }
  end
end
